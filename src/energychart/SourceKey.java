// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** The entities one card reads. Cards that read the same entities share one source. */
final class SourceKey {
    final List<String> buy;
    final List<String> sell;
    final List<String> forecast;
    /** The solar power sensor, or empty. */
    final String pv;
    final String id;

    SourceKey(List<String> buy, List<String> sell, List<String> forecast, String pv) {
        this.buy = Collections.unmodifiableList(buy);
        this.sell = Collections.unmodifiableList(sell);
        this.forecast = Collections.unmodifiableList(forecast);
        this.pv = pv;
        this.id = String.join(",", buy) + "|" + String.join(",", sell) + "|" + String.join(",", forecast) + "|" + pv;
    }

    static SourceKey fromArgs(Map<String, Object> args) {
        List<String> forecast = new ArrayList<>();
        addEntity(forecast, args.get("forecast_today"));
        addEntity(forecast, args.get("forecast_tomorrow"));
        List<String> buy = new ArrayList<>(), sell = new ArrayList<>();
        addEntity(buy, args.get("buy"));
        addEntity(sell, args.get("sell"));
        String pv = entity(args.get("pv"));
        return new SourceKey(buy, sell, forecast, pv == null ? "" : pv);
    }

    boolean hasTemplateEntities() { return !buy.isEmpty() || !sell.isEmpty() || !forecast.isEmpty(); }

    private static void addEntity(List<String> into, Object value) {
        String id = entity(value);
        if (id != null && !into.contains(id)) into.add(id);
    }

    /** A well formed entity ID, or null. The template only ever receives these, as variables. */
    static String entity(Object value) {
        if (!(value instanceof String)) return null;
        String s = ((String) value).trim();
        return HaMessages.ENTITY_ID.matcher(s).matches() && s.length() <= 255 ? s : null;
    }

    @Override public boolean equals(Object o) { return o instanceof SourceKey && ((SourceKey) o).id.equals(id); }

    @Override public int hashCode() { return id.hashCode(); }

    @Override public String toString() { return id; }
}
