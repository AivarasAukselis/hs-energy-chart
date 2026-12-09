// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Fetches what the cards draw. Each distinct set of entities is one source: a Home Assistant template subscription
 * for the price and forecast lists, recorder statistics for solar production and the solar sensor's live state.
 * Cards acquire a source when they appear and release it when they go. Everything runs on one thread of the hub's
 * own; cards read immutable snapshots.
 */
final class EnergyHub {
    /** Told on the hub's thread that a source has new data. Must only ask for a frame. */
    interface Listener { void changed(); }

    static final long STATS_INTERVAL_MS = 5 * 60_000L;
    static final long RETRY_MS = 60_000L;
    static final long LINGER_MS = 20_000L;
    static final long HISTORY_CHUNK_MS = 3 * 3_600_000L;

    private final PluginHost host;
    private final ScheduledExecutorService exec;
    private final Map<String, Source> sources = new HashMap<>();
    private final Map<String, EnergySnapshot> snapshots = new ConcurrentHashMap<>();
    /** Live state of each followed solar sensor, and how many sources follow it. */
    private final Map<String, Live> live = new HashMap<>();
    private volatile boolean stopped;
    private int shownCards = -1;
    private int nextId;
    private String lastStatus = "";
    /** How long a source outlives its last card. Tests shorten it. */
    long lingerMs = LINGER_MS;

    private static final class Live {
        int users;
        double kw = Double.NaN;
        long at;
        double factor = Double.NaN;
    }

    private final class Source {
        final SourceKey key;
        final String subscription;
        final Set<Listener> listeners = new LinkedHashSet<>();
        Series buy = Series.EMPTY, sell = Series.EMPTY, forecast = Series.EMPTY, actual = Series.EMPTY;
        String priceProblem, solarProblem;
        boolean subscribed, loaded, statsBusy;
        long statsAt;
        ScheduledFuture<?> linger, retry;

        Source(SourceKey key) {
            this.key = key;
            this.subscription = "prices-" + (++nextId);
        }
    }

    EnergyHub(PluginHost host) {
        this.host = host;
        this.exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "energy-chart-hub");
            t.setDaemon(true);
            return t;
        });
    }

    /** Follows whether the cards are on screen, so solar statistics are only fetched for a card someone can see. */
    void start() {
        try {
            host.subscribe("dashboard.cards");
            host.executeCommand("getCardState", Collections.emptyMap(), (ok, data, error) -> {
                if (ok && data instanceof Map) post(() -> shown(((Map<?, ?>) data).get("shown")));
            });
        } catch (RuntimeException e) {
            // Older releases: treat the cards as shown.
            host.log("Card state unavailable: " + e.getMessage());
        }
        exec.scheduleWithFixedDelay(() -> safely(this::pollStatistics), STATS_INTERVAL_MS, STATS_INTERVAL_MS / 5,
            TimeUnit.MILLISECONDS);
    }

    void stop() {
        stopped = true;
        exec.shutdownNow();
    }

    void acquire(SourceKey key, Listener listener) {
        post(() -> {
            Source source = sources.get(key.id);
            if (source == null) {
                source = new Source(key);
                sources.put(key.id, source);
                open(source);
            }
            if (source.linger != null) { source.linger.cancel(false); source.linger = null; }
            source.listeners.add(listener);
            if (snapshots.containsKey(key.id)) listener.changed();
            status();
        });
    }

    void release(SourceKey key, Listener listener) {
        post(() -> {
            Source source = sources.get(key.id);
            if (source == null) return;
            source.listeners.remove(listener);
            if (source.listeners.isEmpty() && source.linger == null) {
                // Cards come back after a view switch or an edit: keep the data a moment.
                Source s = source;
                source.linger = exec.schedule(() -> safely(() -> close(s)), lingerMs, TimeUnit.MILLISECONDS);
            }
            status();
        });
    }

    /** The newest data for a source, or null before any. Any thread. */
    EnergySnapshot snapshot(SourceKey key) { return snapshots.get(key.id); }

    void log(String message) {
        try { host.log(message); } catch (RuntimeException ignored) { /* Host revoked. */ }
    }

    void onEvent(String event, Map<String, Object> payload) {
        if (event.equals("ks.dashboard.cards")) {
            post(() -> shown(payload.get("shown")));
        } else if (event.startsWith("ks.ha.subscription.")) {
            String key = event.substring("ks.ha.subscription.".length());
            post(() -> templateEvent(key, payload));
        } else if (event.startsWith("ks.ha.entity.")) {
            String entity = event.substring("ks.ha.entity.".length());
            post(() -> entityEvent(entity, payload));
        }
    }

    // Hub thread from here on.

    private void open(Source source) {
        subscribeTemplate(source);
        String pv = source.key.pv;
        if (!pv.isEmpty()) {
            Live l = live.get(pv);
            if (l == null) {
                l = new Live();
                live.put(pv, l);
                host.subscribe("ha.entity." + pv);
            }
            l.users++;
            fetchStatistics(source);
        }
    }

    private void close(Source source) {
        if (!source.listeners.isEmpty() || sources.get(source.key.id) != source) return;
        sources.remove(source.key.id);
        snapshots.remove(source.key.id);
        if (source.retry != null) source.retry.cancel(false);
        if (source.subscribed) host.haUnsubscribe(source.subscription);
        String pv = source.key.pv;
        Live l = pv.isEmpty() ? null : live.get(pv);
        if (l != null && --l.users <= 0) {
            live.remove(pv);
            host.unsubscribe("ha.entity." + pv);
        }
        status();
    }

    private void subscribeTemplate(Source source) {
        if (!source.key.hasTemplateEntities()) {
            source.loaded = true;
            source.priceProblem = "Choose the price and forecast entities in the card's settings";
            publish(source);
            return;
        }
        host.haSubscribe(source.subscription,
            HaMessages.renderTemplate(source.key.buy, source.key.sell, source.key.forecast),
            (ok, data, error) -> post(() -> {
                if (sources.get(source.key.id) != source) {
                    if (ok) host.haUnsubscribe(source.subscription);
                    return;
                }
                if (ok) {
                    source.subscribed = true;
                } else {
                    source.priceProblem = "Home Assistant: " + error;
                    publish(source);
                    retryTemplate(source);
                }
            }));
    }

    private void retryTemplate(Source source) {
        if (source.retry != null && !source.retry.isDone()) return;
        source.retry = exec.schedule(() -> safely(() -> {
            if (sources.get(source.key.id) == source && !source.subscribed) subscribeTemplate(source);
        }), RETRY_MS, TimeUnit.MILLISECONDS);
    }

    private void templateEvent(String key, Map<String, Object> payload) {
        Source source = null;
        for (Source s : sources.values()) if (s.subscription.equals(key)) source = s;
        if (source == null) return;
        Object type = payload.get("type");
        if ("event".equals(type)) {
            Object event = payload.get("event");
            if (!(event instanceof Map)) return;
            Map<?, ?> e = (Map<?, ?>) event;
            if (e.containsKey("result")) {
                try {
                    Series[] series = HaMessages.templateSeries(e.get("result"));
                    source.buy = series[HaMessages.BUY];
                    source.sell = series[HaMessages.SELL];
                    source.forecast = series[HaMessages.FORECAST];
                    source.priceProblem = source.buy.isEmpty() && source.sell.isEmpty() && source.forecast.isEmpty()
                        ? "No price slots in " + String.join(", ", source.key.buy) : null;
                } catch (RuntimeException ex) {
                    source.priceProblem = "Could not read the price lists: " + ex.getMessage();
                }
                source.loaded = true;
                publish(source);
            } else if (e.containsKey("error")) {
                // Warnings, such as an entity that does not exist yet, come with a level.
                Object level = e.get("level");
                if (!"WARNING".equals(level)) {
                    source.priceProblem = "Template: " + e.get("error");
                    publish(source);
                }
            }
        } else if ("ended".equals(type)) {
            source.subscribed = false;
            source.priceProblem = "Home Assistant ended the price subscription";
            publish(source);
            retryTemplate(source);
        } else if ("too_large".equals(type)) {
            source.priceProblem = "The price lists are too large for one update";
            publish(source);
        } else if ("resubscribed".equals(type)) {
            fetchStatistics(source);
        }
    }

    private void entityEvent(String entity, Map<String, Object> payload) {
        Live l = live.get(entity);
        if (l == null) return;
        Object attributes = payload.get("attributes");
        Object unit = attributes instanceof Map ? ((Map<?, ?>) attributes).get("unit_of_measurement") : null;
        double v = "available".equals(payload.get("status")) ? HaMessages.num(payload.get("state")) : Double.NaN;
        if (Double.isFinite(v)) {
            l.factor = HaMessages.kwFactor(unit, v);
            l.kw = v * l.factor;
            l.at = System.currentTimeMillis();
        } else {
            l.kw = Double.NaN;
        }
        for (Source s : sources.values()) if (s.key.pv.equals(entity)) publish(s);
    }

    private void shown(Object value) {
        int was = shownCards;
        shownCards = value instanceof Number ? ((Number) value).intValue() : -1;
        if (was == 0 && shownCards != 0) {
            // Back on screen: production may be stale by now.
            for (Source s : sources.values()) fetchStatistics(s);
        }
    }

    private void pollStatistics() {
        if (shownCards == 0) return;
        long now = System.currentTimeMillis();
        for (Source s : sources.values()) {
            if (now - s.statsAt >= STATS_INTERVAL_MS - 1_000) fetchStatistics(s);
        }
    }

    /** From the earliest any card shows, today's midnight or three hours ago, to now. */
    static long statisticsStart(long now, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return Math.min(c.getTimeInMillis(), now - 3 * 3_600_000L);
    }

    private void fetchStatistics(Source source) {
        String pv = source.key.pv;
        if (pv.isEmpty() || source.statsBusy) return;
        source.statsBusy = true;
        source.statsAt = System.currentTimeMillis();
        long to = source.statsAt;
        long from = statisticsStart(to, TimeZone.getDefault());
        host.haCall(HaMessages.statistics(pv, from, to), (ok, data, error) -> post(() -> {
            if (sources.get(source.key.id) != source) { source.statsBusy = false; return; }
            Series series = ok ? HaMessages.statisticsSeries(data, pv) : Series.EMPTY;
            if (!series.isEmpty()) {
                source.statsBusy = false;
                source.actual = series;
                source.solarProblem = null;
                publish(source);
            } else {
                // No long-term statistics (no state_class), or none yet: read the raw history in parts.
                fetchHistory(source, from, to, from, new ArrayList<>());
            }
        }));
    }

    private void fetchHistory(Source source, long from, long to, long chunk, List<double[]> points) {
        String pv = source.key.pv;
        if (sources.get(source.key.id) != source) { source.statsBusy = false; return; }
        if (chunk >= to) {
            source.statsBusy = false;
            Live l = live.get(pv);
            double sample = points.isEmpty() ? 0 : points.get(points.size() - 1)[1];
            double factor = l != null && Double.isFinite(l.factor) ? l.factor : HaMessages.kwFactor(null, maxAbs(points, sample));
            source.actual = HaMessages.holdAverage(points, from, to, 300_000L, factor);
            source.solarProblem = source.actual.isEmpty() ? "No production history for " + pv : null;
            publish(source);
            return;
        }
        long end = Math.min(chunk + HISTORY_CHUNK_MS, to);
        host.haCall(HaMessages.history(pv, chunk, end), (ok, data, error) -> post(() -> {
            if (!ok) {
                source.statsBusy = false;
                source.solarProblem = "Solar history: " + error;
                publish(source);
                return;
            }
            points.addAll(HaMessages.historyPoints(data, pv));
            fetchHistory(source, from, to, end, points);
        }));
    }

    private static double maxAbs(List<double[]> points, double fallback) {
        double m = Math.abs(fallback);
        for (double[] p : points) if (Double.isFinite(p[1])) m = Math.max(m, Math.abs(p[1]));
        return m;
    }

    private void publish(Source source) {
        if (sources.get(source.key.id) != source) return;
        Live l = source.key.pv.isEmpty() ? null : live.get(source.key.pv);
        String problem = source.priceProblem != null ? source.priceProblem : source.solarProblem;
        snapshots.put(source.key.id, new EnergySnapshot(source.buy, source.sell, source.forecast, source.actual,
            l == null ? Double.NaN : l.kw, l == null ? 0 : l.at, problem, source.loaded));
        for (Listener listener : new ArrayList<>(source.listeners)) {
            try { listener.changed(); } catch (RuntimeException e) { log("Card update failed: " + e); }
        }
        status();
    }

    private void status() {
        int cards = 0;
        StringBuilder b = new StringBuilder();
        String problem = null;
        for (Source s : sources.values()) {
            cards += s.listeners.size();
            if (b.length() > 0) b.append(" · ");
            b.append(s.buy.size()).append(" buy, ").append(s.sell.size()).append(" sell, ")
                .append(s.forecast.size()).append(" forecast slots, ").append(s.actual.size()).append(" production points");
            if (problem == null) problem = s.priceProblem != null ? s.priceProblem : s.solarProblem;
        }
        String text = sources.isEmpty() ? "No card on a dashboard yet"
            : (cards == 1 ? "1 card: " : cards + " cards: ") + b + (problem == null ? "" : ". " + problem);
        if (text.length() > 990) text = text.substring(0, 990);
        if (text.equals(lastStatus)) return;
        lastStatus = text;
        try { host.status(text, problem != null); } catch (RuntimeException ignored) { /* Older release or stopped. */ }
    }

    private void post(Runnable task) {
        if (stopped) return;
        try { exec.execute(() -> safely(task)); } catch (RuntimeException ignored) { /* Shut down. */ }
    }

    private void safely(Runnable task) {
        if (stopped) return;
        try {
            task.run();
        } catch (RuntimeException e) {
            // A revoked host throws once the plugin stops; anything else is a bug worth a line in the log.
            if (!stopped) log("Energy chart: " + e);
        }
    }

    /** For tests: runs queued work and waits for it. */
    void drain() throws InterruptedException {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        exec.execute(done::countDown);
        done.await(5, TimeUnit.SECONDS);
    }

    /** For tests and the status line. */
    List<String> sourceIds() { return new ArrayList<>(sources.keySet()); }
}
