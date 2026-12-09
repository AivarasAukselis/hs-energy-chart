// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicInteger;
import me.jxl.kiosk.plugins.PluginHost;

/** Runs on a plain JVM: data parsing, bucketing, axes, colors and the hub's conversation with Home Assistant. */
public final class EnergyChartTest {
    static final TimeZone AMS = TimeZone.getTimeZone("Europe/Amsterdam");
    static int checks;

    public static void main(String[] args) throws Exception {
        TimeZone.setDefault(AMS);
        json();
        templateSeries();
        seriesInfersEnds();
        isoTimes();
        hourlyBuckets();
        nativeSlots();
        spans();
        daylightSavingDay();
        axes();
        extremes();
        productionPoints();
        colors();
        labels();
        holdAverage();
        hub();
        System.out.println("EnergyChartTest: " + checks + " checks passed");
    }

    static void json() {
        Object v = Json.parse(" {\"a\": [1, 2.5, -3e2], \"b\": \"x\\\"y\\u00e9\", \"c\": null, \"d\": true} ");
        Map<?, ?> m = (Map<?, ?>) v;
        eq(Arrays.asList(1.0, 2.5, -300.0), m.get("a"), "json array");
        eq("x\"yé", m.get("b"), "json string");
        eq(null, m.get("c"), "json null");
        eq(Boolean.TRUE, m.get("d"), "json bool");
        boolean threw = false;
        try { Json.parse("[1, 2"); } catch (IllegalArgumentException e) { threw = true; }
        check(threw, "json rejects truncated input");
    }

    static void templateSeries() {
        long t = at(2026, 12, 9, 0, 0) / 1000;
        List<Object> rows = new ArrayList<>();
        // Buy with ends, sell without, forecast without; one duplicate start.
        for (int i = 0; i < 4; i++) rows.add(Arrays.asList(0, t + i * 900, t + (i + 1) * 900, 0.30 + i / 100.0));
        rows.add(Arrays.asList(0, t, t + 900, 9.99));
        for (int i = 0; i < 4; i++) rows.add(Arrays.asList(1, t + i * 900, 0, 0.10));
        for (int i = 0; i < 3; i++) rows.add(Arrays.asList(2, t + i * 1800, 0, 1.5));
        Series[] s = HaMessages.templateSeries(rows);
        eq(4, s[0].size(), "buy slots, duplicate dropped");
        approx(0.30, s[0].value[0], "first row wins for a start");
        eq((t + 900) * 1000, s[1].end[0], "sell end from next start");
        eq((t + 3600) * 1000, s[1].end[3], "last sell end from usual length");
        eq((t + 5400) * 1000, s[2].end[2], "forecast end from usual length");

        Series[] fromText = HaMessages.templateSeries("[[0, " + t + ", 0, 0.25], [1, " + t + ", 0, -0.02]]");
        approx(0.25, fromText[0].value[0], "template result as JSON text");
        approx(-0.02, fromText[1].value[0], "negative sell price");
    }

    static void seriesInfersEnds() {
        List<double[]> rows = new ArrayList<>();
        rows.add(new double[] {0, 0, 1});
        rows.add(new double[] {3_600_000, 0, 2});
        // A gap of a day: the last slot before it keeps the usual length.
        rows.add(new double[] {90_000_000, 0, 3});
        Series s = Series.fromRows(rows, 900_000);
        eq(3_600_000L, s.end[0], "end at next start");
        eq(7_200_000L, s.end[1], "end before a gap uses the usual length");
        eq(93_600_000L, s.end[2], "last end uses the usual length");
    }

    static void isoTimes() {
        approx(at(2026, 12, 9, 14, 15), HaMessages.parseIso("2026-12-09T14:15:00+01:00"), "iso with offset");
        approx(at(2026, 12, 9, 14, 15), HaMessages.parseIso("2026-12-09T13:15:00.123456Z"), "iso Z with fractions");
        approx(at(2026, 12, 9, 14, 15), HaMessages.time(at(2026, 12, 9, 14, 15) / 1000.0), "seconds to ms");
        check(Double.isNaN(HaMessages.parseIso("soon")), "bad iso is NaN");
        eq("2026-12-09T13:15:00Z", HaMessages.iso(at(2026, 12, 9, 14, 15)), "iso output in UTC");
    }

    static void hourlyBuckets() {
        long now = at(2026, 12, 9, 17, 52);
        ChartModel m = new ChartModel(quarterHours(now, 48), options("hour", "today_tomorrow"), now, AMS);
        eq(48, m.buy.size(), "48 hourly bars");
        ChartModel.Slot first = m.buy.get(0);
        approx((0.30 + 0.31 + 0.32 + 0.33) / 4, first.value, "hourly mean of four quarters");
        eq(at(2026, 12, 9, 0, 0), first.start, "bar starts at local midnight");
        eq(17, m.current, "current bar is 17:00");
        eq(at(2026, 12, 10, 0, 0), (long) m.midnights.get(0), "midnight separator");
    }

    static void nativeSlots() {
        long now = at(2026, 12, 9, 17, 52);
        ChartModel m = new ChartModel(quarterHours(now, 48), options("native", "today_tomorrow"), now, AMS);
        eq(192, m.buy.size(), "quarter-hour bars as published");
        eq(17 * 4 + 3, m.current, "current quarter");
    }

    static void spans() {
        long now = at(2026, 12, 9, 9, 30);
        ChartModel todayOnly = new ChartModel(quarterHours(now, 24), options("hour", "auto"), now, AMS);
        eq(24 * ChartModel.HOUR, todayOnly.to - todayOnly.from, "auto without tomorrow is today");
        ChartModel both = new ChartModel(quarterHours(now, 48), options("hour", "auto"), now, AMS);
        eq(48 * ChartModel.HOUR, both.to - both.from, "auto with tomorrow is two days");
        ChartModel rolling = new ChartModel(quarterHours(now, 48), options("hour", "rolling"), now, AMS);
        eq(at(2026, 12, 9, 7, 0), rolling.from, "rolling starts two hours back");
        eq(24, rolling.buy.size(), "rolling shows 24 hours");
    }

    static void daylightSavingDay() {
        long now = at(2027, 3, 28, 12, 0);
        ChartModel m = new ChartModel(quarterHours(now, 23), options("hour", "today"), now, AMS);
        eq(23 * ChartModel.HOUR, m.to - m.from, "spring forward day has 23 hours");
        eq(23, m.buy.size(), "23 bars");
    }

    static void axes() {
        long now = at(2027, 5, 18, 13, 0);
        List<double[]> buy = new ArrayList<>(), sell = new ArrayList<>(), fc = new ArrayList<>();
        long day = ChartModel.startOfDay(now, AMS);
        for (int h = 0; h < 24; h++) {
            long s = day + h * ChartModel.HOUR;
            buy.add(new double[] {s, s + ChartModel.HOUR, 0.12 + h / 100.0});
            sell.add(new double[] {s, s + ChartModel.HOUR, h == 12 ? -0.06 : 0.05});
            fc.add(new double[] {s, s + ChartModel.HOUR, h == 13 ? 6.3 : 1});
        }
        EnergySnapshot d = new EnergySnapshot(Series.fromRows(buy, 0), Series.fromRows(sell, 0), Series.fromRows(fc, 0),
            Series.EMPTY, Double.NaN, 0, null, true);
        ChartModel m = new ChartModel(d, options("hour", "today"), now, AMS);
        check(m.priceMin() <= -0.06 + 1e-9, "price axis reaches the negative sell price");
        check(m.priceMax() >= 0.40 - 1e-9, "price axis reaches the minimum top");
        check(m.up + m.down <= 5, "at most five grid steps");
        check(m.kwMax() >= 6.3 - 1e-9, "kW axis reaches the forecast peak");
        check(m.kwMax() < 6.3 * 1.5, "kW axis is not wasteful");
        approx(0, m.priceMin() / m.priceStep * m.kwStep + m.down * m.kwStep, "kW zero shares the price zero line");

        ChartModel empty = new ChartModel(null, options("hour", "today"), now, AMS);
        check(!empty.hasData, "no data");
        approx(1.0, empty.kwMax(), "kW axis is at least 1");
    }

    static void extremes() {
        long now = at(2026, 12, 9, 10, 20);
        List<double[]> buy = new ArrayList<>();
        long day = ChartModel.startOfDay(now, AMS);
        double[] v = {0.05, 0.40, 0.30, 0.10, 0.20, 0.35, 0.33, 0.31, 0.29, 0.28, 0.27, 0.26};
        for (int h = 0; h < 24; h++) {
            long s = day + h * ChartModel.HOUR;
            buy.add(new double[] {s, s + ChartModel.HOUR, h < v.length ? v[h] : 0.25 + h / 1000.0});
        }
        EnergySnapshot d = new EnergySnapshot(Series.fromRows(buy, 0), Series.EMPTY, Series.EMPTY, Series.EMPTY,
            Double.NaN, 0, null, true);
        ChartModel m = new ChartModel(d, options("hour", "today"), now, AMS);
        eq(10, m.current, "current hour");
        eq(23, m.dearest, "dearest hour ahead ignores the past 0.40");
        eq(11, m.cheapest, "cheapest hour ahead ignores the past 0.05");
    }

    static void productionPoints() {
        long now = at(2026, 12, 9, 13, 20);
        long day = ChartModel.startOfDay(now, AMS);
        List<double[]> act = new ArrayList<>();
        for (long s = day + 12 * ChartModel.HOUR; s + 300_000 <= now; s += 300_000) act.add(new double[] {s, s + 300_000, 1});
        EnergySnapshot d = new EnergySnapshot(Series.EMPTY, Series.EMPTY, Series.EMPTY, Series.fromRows(act, 300_000),
            0.8, now, null, true);
        ChartModel m = new ChartModel(d, options("hour", "today"), now, AMS);
        eq(2, m.actual.size(), "two production buckets");
        eq(day + 12 * ChartModel.HOUR + 30 * 60_000, m.actual.get(0).x, "full hour at its middle");
        eq(day + 13 * ChartModel.HOUR + 10 * 60_000, m.actual.get(1).x, "partial hour at the middle of its data");
        approx(0.8, m.liveKw, "live value");
    }

    static void colors() {
        eq(0xff1b9fd5, Colors.parse("#1b9fd5", 0), "hex");
        eq(0x80112233, Colors.parse("#11223380", 0), "flutter #rrggbbaa");
        eq(0xffffc107, Colors.parse("amber", 0), "name");
        eq(0x80ff0000, Colors.parse("rgba(255, 0, 0, 0.5)", 0) & 0xffffffff, "rgba");
        ChartOptions o = options("hour", "today");
        eq(0xff1b9fd5, o.priceColor(-0.05), "negative price is blue, unblended");
        eq(0xfff24949, o.priceColor(0.9), "above the last threshold");
        eq(Colors.mix(0xfff5ff57, 0xffff7400, 0.5), o.priceColor(0.3), "blended halfway");

        Map<String, Object> a = baseArgs();
        Map<String, Object> hi = new HashMap<>(), lo = new HashMap<>();
        hi.put("value", 0.3);
        hi.put("color", "#ff0000");
        lo.put("value", "0.1");
        lo.put("color", "#00ff00");
        a.put("thresholds", Arrays.asList(hi, lo));
        a.put("blend", false);
        ChartOptions custom = ChartOptions.from(a);
        eq(0xff00ff00, custom.priceColor(0.2), "custom thresholds are sorted");
        eq(0xff00ff00, custom.priceColor(0.0), "below the first threshold takes its color");
        eq(0xffff0000, custom.priceColor(0.31), "custom top band");
    }

    static void labels() {
        eq("0.25", ChartPainter.kw(0.25), "kW quarter");
        eq("1.5", ChartPainter.kw(1.5), "kW half");
        eq("2", ChartPainter.kw(2.0), "kW whole");
        eq("0.40", ChartPainter.price(0.4, 0.1), "price");
        eq("0.00", ChartPainter.price(-1e-12, 0.1), "no negative zero");
    }

    static void holdAverage() {
        // 1000 W for 2 minutes, then 4000 W for 3 minutes: 2800 W over five minutes.
        List<double[]> points = new ArrayList<>();
        points.add(new double[] {0, 1000});
        points.add(new double[] {120_000, 4000});
        Series s = HaMessages.holdAverage(points, 0, 300_000, 300_000, 0.001);
        eq(1, s.size(), "one bucket");
        approx(2.8, s.value[0], "time weighted mean in kW");
        approx(0.001, HaMessages.kwFactor("W", 5), "watts");
        approx(1, HaMessages.kwFactor("kW", 5), "kilowatts");
        approx(0.001, HaMessages.kwFactor(null, 2500), "no unit, large reading");
    }

    static void hub() throws Exception {
        FakeHost host = new FakeHost();
        EnergyHub hub = new EnergyHub(host);
        hub.lingerMs = 0;
        hub.start();
        hub.drain();
        eq(Collections.singletonList("dashboard.cards"), host.subscribed, "follows card visibility");

        SourceKey key = SourceKey.fromArgs(baseArgs());
        AtomicInteger changes = new AtomicInteger();
        EnergyHub.Listener listener = changes::incrementAndGet;
        hub.acquire(key, listener);
        hub.drain();
        eq(1, host.templates.size(), "one template subscription");
        Map<String, Object> message = host.templates.get("prices-1");
        eq("render_template", message.get("type"), "render_template");
        Map<?, ?> vars = (Map<?, ?>) message.get("variables");
        List<?> groups = (List<?>) vars.get("groups");
        eq(Collections.singletonList("sensor.buy"), groups.get(0), "buy group");
        eq(Arrays.asList("sensor.fc_today", "sensor.fc_tomorrow"), groups.get(2), "forecast group");
        check(!((String) message.get("template")).contains("sensor."), "entity IDs travel as variables");
        check(host.subscribed.contains("ha.entity.sensor.pv"), "follows the solar sensor");
        eq("recorder/statistics_during_period", host.calls.get(0).get("type"), "asks for statistics");

        // A second card with the same entities shares the source.
        AtomicInteger other = new AtomicInteger();
        hub.acquire(key, other::incrementAndGet);
        hub.drain();
        eq(1, host.templates.size(), "shared source");

        long t = at(2026, 12, 9, 0, 0) / 1000;
        host.templateCallbacks.get("prices-1").onResult(true, null, null);
        Map<String, Object> event = new HashMap<>();
        event.put("result", Arrays.asList(Arrays.asList(0, t, t + 3600, 0.33), Arrays.asList(1, t, 0, 0.31)));
        Map<String, Object> payload = new HashMap<>();
        payload.put("type", "event");
        payload.put("event", event);
        hub.onEvent("ks.ha.subscription.prices-1", payload);
        hub.drain();
        EnergySnapshot snap = hub.snapshot(key);
        check(snap != null && snap.loaded, "snapshot published");
        approx(0.33, snap.buy.value[0], "buy price arrives");
        check(changes.get() >= 1 && other.get() >= 1, "both cards asked to draw");

        Map<String, Object> stats = new HashMap<>();
        List<Object> list = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("start", (t + i * 300) * 1000.0);
            row.put("end", (t + i * 300 + 300) * 1000.0);
            row.put("mean", 1.25);
            list.add(row);
        }
        stats.put("sensor.pv", list);
        host.callbacks.get(0).onResult(true, stats, null);
        hub.drain();
        eq(3, hub.snapshot(key).actual.size(), "production from statistics");

        Map<String, Object> state = new HashMap<>();
        state.put("status", "available");
        state.put("state", "2150");
        state.put("attributes", Collections.singletonMap("unit_of_measurement", "W"));
        hub.onEvent("ks.ha.entity.sensor.pv", state);
        hub.drain();
        approx(2.15, hub.snapshot(key).liveKw, "live power in kW");

        // A template error is shown, not thrown.
        Map<String, Object> error = new HashMap<>();
        error.put("error", "UndefinedError: boom");
        error.put("level", "ERROR");
        payload.put("event", error);
        hub.onEvent("ks.ha.subscription.prices-1", payload);
        hub.drain();
        check(hub.snapshot(key).problem.contains("boom"), "template error reaches the card");

        // Statistics without data fall back to the raw history, in parts.
        SourceKey second = new SourceKey(Collections.singletonList("sensor.buy"), new ArrayList<>(), new ArrayList<>(),
            "sensor.pv2");
        hub.acquire(second, () -> { });
        hub.drain();
        int last = host.calls.size() - 1;
        host.callbacks.get(last).onResult(true, Collections.emptyMap(), null);
        hub.drain();
        eq("history/history_during_period", host.calls.get(last + 1).get("type"), "history fallback");

        hub.release(key, listener);
        hub.drain();
        eq(2, hub.sourceIds().size(), "a source stays while one card reads it");
        hub.release(key, other::incrementAndGet);
        hub.drain();
        Thread.sleep(50);
        hub.drain();
        check(hub.sourceIds().size() == 2, "release needs the same listener");
        hub.stop();
    }

    // Helpers.

    static Map<String, Object> baseArgs() {
        Map<String, Object> a = new HashMap<>();
        a.put("buy", "sensor.buy");
        a.put("sell", "sensor.sell");
        a.put("forecast_today", "sensor.fc_today");
        a.put("forecast_tomorrow", "sensor.fc_tomorrow");
        a.put("pv", "sensor.pv");
        a.put("price_top", 40);
        return a;
    }

    static ChartOptions options(String resolution, String span) {
        Map<String, Object> a = baseArgs();
        a.put("resolution", resolution);
        a.put("span", span);
        return ChartOptions.from(a);
    }

    /** Quarter-hour buy and sell prices from local midnight for some hours: 0.30, 0.31, 0.32, 0.33 each hour. */
    static EnergySnapshot quarterHours(long now, int hours) {
        long day = ChartModel.startOfDay(now, AMS);
        List<double[]> buy = new ArrayList<>(), sell = new ArrayList<>();
        for (int q = 0; q < hours * 4; q++) {
            long s = day + q * 900_000L;
            buy.add(new double[] {s, s + 900_000, 0.30 + (q % 4) / 100.0});
            sell.add(new double[] {s, s + 900_000, 0.1});
        }
        return new EnergySnapshot(Series.fromRows(buy, 0), Series.fromRows(sell, 0), Series.EMPTY, Series.EMPTY,
            Double.NaN, 0, null, true);
    }

    static long at(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(AMS);
        c.clear();
        c.set(y, mo - 1, d, h, mi);
        return c.getTimeInMillis();
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }

    static void eq(Object expected, Object actual, String what) {
        boolean same = expected == null ? actual == null : expected.equals(actual)
            || (expected instanceof Number && actual instanceof Number
                && ((Number) expected).doubleValue() == ((Number) actual).doubleValue());
        if (!same) throw new AssertionError(what + ": expected " + expected + " but was " + actual);
        checks++;
    }

    static void approx(double expected, double actual, String what) {
        if (Math.abs(expected - actual) > 1e-6) throw new AssertionError(what + ": expected " + expected + " but was " + actual);
        checks++;
    }

    /** Records what the hub asks of Kiosk Satellite. Callbacks run when the test says. */
    static final class FakeHost implements PluginHost {
        final List<String> subscribed = new ArrayList<>();
        final Map<String, Map<String, Object>> templates = new LinkedHashMap<>();
        final Map<String, CommandCallback> templateCallbacks = new HashMap<>();
        final List<Map<String, Object>> calls = new ArrayList<>();
        final List<CommandCallback> callbacks = new ArrayList<>();

        @Override public synchronized void subscribe(String event) { subscribed.add(event); }
        @Override public synchronized void unsubscribe(String event) { subscribed.remove(event); }
        @Override public void executeCommand(String command, Map<String, Object> arguments, CommandCallback callback) {
            if (command.equals("getCardState")) callback.onResult(true, Collections.singletonMap("shown", 1), null);
        }
        @Override public synchronized void haCall(Map<String, Object> message, CommandCallback callback) {
            calls.add(message);
            callbacks.add(callback);
        }
        @Override public synchronized void haSubscribe(String key, Map<String, Object> message, CommandCallback callback) {
            templates.put(key, message);
            templateCallbacks.put(key, callback);
        }
        @Override public synchronized void haUnsubscribe(String key) { templates.remove(key); }
        @Override public void status(String message, boolean error) { }
        @Override public void showWindow(String title, String message, String buttonLabel) { }
        @Override public void hideWindow() { }
        @Override public void log(String message) { System.out.println("log: " + message); }
    }
}
