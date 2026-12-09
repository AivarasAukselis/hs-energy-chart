// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Pattern;

/** The Home Assistant WebSocket messages the plugin sends, and readers for what comes back. */
final class HaMessages {
    private HaMessages() {}

    static final Pattern ENTITY_ID = Pattern.compile("[a-z0-9_]+\\.[a-z0-9_]+");

    /** Series index in the template's rows. */
    static final int BUY = 0, SELL = 1, FORECAST = 2;

    /**
     * Reduces the price and forecast lists to rows of [series, start s, end s or 0, value] inside Home Assistant, so
     * the result stays small whatever the attributes hold. Reads Solar &amp; Battery Payback and other Predbat style
     * lists (raw_today, raw_tomorrow), Solcast (detailedForecast) and lists named prices or forecast.
     */
    static final String TEMPLATE = String.join("",
        "{%- set ns = namespace(rows=[]) -%}",
        "{%- for group in groups -%}{%- set g = loop.index0 -%}",
        "{%- for id in group -%}",
        "{%- for key in ['raw_today', 'raw_tomorrow', 'detailedForecast', 'prices', 'forecast'] -%}",
        "{%- set items = state_attr(id, key) -%}",
        "{%- if items is not none and items is iterable and items is not string and items is not mapping -%}",
        "{%- for e in items if e is mapping -%}",
        "{%- set t = namespace(s=none, e=none, v=none) -%}",
        "{%- for k in ['start', 'period_start', 'startsAt', 'from', 'time', 'timestamp'] -%}",
        "{%- if t.s is none and e[k] is defined and e[k] is not none -%}{%- set t.s = e[k] -%}{%- endif -%}{%- endfor -%}",
        "{%- for k in ['end', 'period_end', 'endsAt', 'till', 'to'] -%}",
        "{%- if t.e is none and e[k] is defined and e[k] is not none -%}{%- set t.e = e[k] -%}{%- endif -%}{%- endfor -%}",
        "{%- for k in ['value', 'price', 'total', 'pv_estimate'] -%}",
        "{%- if t.v is none and e[k] is defined and e[k] is not none -%}{%- set t.v = e[k] -%}{%- endif -%}{%- endfor -%}",
        "{%- set s = as_timestamp(t.s, none) if t.s is not none else none -%}",
        "{%- set v = (t.v | float(none)) if t.v is not none else none -%}",
        "{%- if s is not none and v is not none -%}",
        "{%- set en = as_timestamp(t.e, none) if t.e is not none else none -%}",
        "{%- set ns.rows = ns.rows + [[g, s | int, (en | int) if en is not none else 0, v | round(5)]] -%}",
        "{%- endif -%}{%- endfor -%}{%- endif -%}{%- endfor -%}{%- endfor -%}{%- endfor -%}",
        "{{ ns.rows | tojson }}");

    static Map<String, Object> renderTemplate(List<String> buy, List<String> sell, List<String> forecast) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("groups", Arrays.asList(new ArrayList<>(buy), new ArrayList<>(sell), new ArrayList<>(forecast)));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "render_template");
        m.put("template", TEMPLATE);
        m.put("variables", variables);
        m.put("report_errors", true);
        m.put("strict", false);
        return m;
    }

    /** Five-minute mean solar power, converted to kW by Home Assistant's own unit conversion. */
    static Map<String, Object> statistics(String entityId, long fromMs, long toMs) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "recorder/statistics_during_period");
        m.put("start_time", iso(fromMs));
        m.put("end_time", iso(toMs));
        m.put("statistic_ids", Collections.singletonList(entityId));
        m.put("period", "5minute");
        m.put("types", Collections.singletonList("mean"));
        m.put("units", Collections.singletonMap("power", "kW"));
        return m;
    }

    /** Raw states, for a solar sensor without long-term statistics. */
    static Map<String, Object> history(String entityId, long fromMs, long toMs) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "history/history_during_period");
        m.put("start_time", iso(fromMs));
        m.put("end_time", iso(toMs));
        m.put("entity_ids", Collections.singletonList(entityId));
        m.put("minimal_response", true);
        m.put("no_attributes", true);
        m.put("significant_changes_only", false);
        return m;
    }

    /** Price and forecast series from a template result, which Home Assistant sends as a list or as JSON text. */
    static Series[] templateSeries(Object result) {
        Object rows = result instanceof String ? Json.parse(((String) result).trim()) : result;
        List<List<double[]>> groups = new ArrayList<>();
        for (int g = 0; g < 3; g++) groups.add(new ArrayList<>());
        if (rows instanceof List) {
            for (Object row : (List<?>) rows) {
                if (!(row instanceof List) || ((List<?>) row).size() < 4) continue;
                List<?> r = (List<?>) row;
                double g = num(r.get(0)), s = num(r.get(1)), e = num(r.get(2)), v = num(r.get(3));
                if (!(g >= 0 && g < 3) || !Double.isFinite(s) || !Double.isFinite(v)) continue;
                groups.get((int) g).add(new double[] {s * 1000, Double.isFinite(e) ? e * 1000 : 0, v});
            }
        } else {
            throw new IllegalArgumentException("Unexpected template result");
        }
        return new Series[] {
            Series.fromRows(groups.get(BUY), 3_600_000L),
            Series.fromRows(groups.get(SELL), 3_600_000L),
            Series.fromRows(groups.get(FORECAST), 1_800_000L),
        };
    }

    /** Five-minute means from a statistics result: {entity: [{start, end, mean}]}. Times are ms or ISO text. */
    static Series statisticsSeries(Object result, String entityId) {
        if (!(result instanceof Map)) return Series.EMPTY;
        Object list = ((Map<?, ?>) result).get(entityId);
        if (!(list instanceof List)) return Series.EMPTY;
        List<double[]> rows = new ArrayList<>();
        for (Object item : (List<?>) list) {
            if (!(item instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) item;
            double start = time(m.get("start")), end = time(m.get("end")), mean = num(m.get("mean"));
            if (Double.isFinite(start) && Double.isFinite(mean)) rows.add(new double[] {start, Double.isFinite(end) ? end : 0, mean});
        }
        return Series.fromRows(rows, 300_000L);
    }

    /**
     * Raw states from a minimal history result, {entity: [{s, lu}]}, as numbers in the sensor's unit. Each row's
     * value is the state, held until the next change.
     */
    static List<double[]> historyPoints(Object result, String entityId) {
        List<double[]> points = new ArrayList<>();
        if (!(result instanceof Map)) return points;
        Object list = ((Map<?, ?>) result).get(entityId);
        if (!(list instanceof List)) return points;
        for (Object item : (List<?>) list) {
            if (!(item instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) item;
            Object state = m.containsKey("s") ? m.get("s") : m.get("state");
            Object when = m.containsKey("lu") ? m.get("lu") : m.containsKey("lc") ? m.get("lc") : m.get("last_updated");
            double t = time(when), v = num(state);
            if (Double.isFinite(t)) points.add(new double[] {t, v});
        }
        return points;
    }

    /** Time-weighted means over fixed buckets of held values; buckets without any reading are left out. */
    static Series holdAverage(List<double[]> points, long from, long to, long bucket, double factor) {
        List<double[]> rows = new ArrayList<>();
        if (points.isEmpty()) return Series.EMPTY;
        points.sort((a, b) -> Double.compare(a[0], b[0]));
        for (long b0 = from - Math.floorMod(from, bucket); b0 < to; b0 += bucket) {
            long b1 = Math.min(b0 + bucket, to);
            double sum = 0, covered = 0;
            for (int k = 0; k < points.size(); k++) {
                double t0 = points.get(k)[0];
                double t1 = k + 1 < points.size() ? points.get(k + 1)[0] : to;
                double v = points.get(k)[1];
                double a = Math.max(t0, b0), b = Math.min(t1, b1);
                if (b <= a || !Double.isFinite(v)) continue;
                sum += v * (b - a);
                covered += b - a;
            }
            if (covered > 0) rows.add(new double[] {b0, b1, sum / covered * factor});
        }
        return Series.fromRows(rows, bucket);
    }

    /** kW per unit of a power sensor's state. */
    static double kwFactor(Object unit, double sample) {
        String u = unit instanceof String ? ((String) unit).trim() : "";
        if (u.equals("W")) return 0.001;
        if (u.equals("kW")) return 1;
        if (u.equals("MW")) return 1000;
        // No unit: a reading above 100 is surely watts.
        return Math.abs(sample) > 100 ? 0.001 : 1;
    }

    static double num(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        if (o instanceof String) {
            try { return Double.parseDouble(((String) o).trim()); } catch (NumberFormatException e) { return Double.NaN; }
        }
        return Double.NaN;
    }

    /** Epoch ms from ms, seconds or ISO 8601 text. */
    static double time(Object o) {
        if (o instanceof Number) {
            double v = ((Number) o).doubleValue();
            return v < 1e11 ? v * 1000 : v;
        }
        if (o instanceof String) return parseIso((String) o);
        return Double.NaN;
    }

    static String iso(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    /** ISO 8601 with an offset or Z, with or without fractions. Android 7 has no java.time. */
    static double parseIso(String text) {
        String s = text.trim().replace(' ', 'T');
        // Drop fractions of a second: SimpleDateFormat would read them as milliseconds.
        s = s.replaceAll("(\\d{2}:\\d{2}:\\d{2})\\.\\d+", "$1");
        if (s.endsWith("Z")) s = s.substring(0, s.length() - 1) + "+00:00";
        for (String pattern : new String[] {"yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mmXXX"}) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
                f.setLenient(false);
                return f.parse(s).getTime();
            } catch (ParseException | IllegalArgumentException ignored) {
                // Try the next pattern.
            }
        }
        return Double.NaN;
    }
}
