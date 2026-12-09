// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** One card's settings and skin colors, read from its texture block's args. */
final class ChartOptions {
    enum Span { AUTO, TODAY_TOMORROW, TODAY, ROLLING }
    enum SellStyle { STEP, MARKER, OFF }

    /** The default price colors: from each value up, in EUR/kWh. A band starting below zero is never blended. */
    static final double[] DEFAULT_VALUES = {-999, 0, 0.15, 0.2, 0.4, 0.6};
    static final int[] DEFAULT_COLORS = {0xff1b9fd5, 0xff1aa000, 0xff8ada61, 0xfff5ff57, 0xffff7400, 0xfff24949};

    final SourceKey source;
    final Span span;
    final boolean hourly;
    final SellStyle sellStyle;
    final int sellColor, solarColor;
    final boolean showForecast, showActual, showExtremes, dimPast, blend;
    /** The price axis reaches at least this, EUR/kWh. */
    final double priceTop;
    final double[] thresholdValues;
    final int[] thresholdColors;
    final int text, muted, primary, border, card;
    final boolean dark;

    private ChartOptions(Map<String, Object> a) {
        source = SourceKey.fromArgs(a);
        span = span(a.get("span"));
        hourly = !"native".equals(a.get("resolution"));
        Object style = a.get("sell_style");
        sellStyle = "marker".equals(style) ? SellStyle.MARKER : "off".equals(style) ? SellStyle.OFF : SellStyle.STEP;
        sellColor = Colors.parse(a.get("sell_color"), 0xffb388ff);
        solarColor = Colors.parse(a.get("solar_color"), 0xffffd400);
        showForecast = bool(a.get("show_forecast"), true);
        showActual = bool(a.get("show_actual"), true);
        showExtremes = bool(a.get("show_extremes"), true);
        dimPast = bool(a.get("dim_past"), true);
        blend = bool(a.get("blend"), true);
        double top = HaMessages.num(a.get("price_top"));
        priceTop = Double.isFinite(top) ? Math.max(0, top) / 100.0 : 0.4;
        dark = bool(a.get("dark"), true);
        text = Colors.parse(a.get("text"), dark ? 0xffe8eaed : 0xff1f1f1f);
        muted = Colors.parse(a.get("muted"), dark ? 0xff9aa0a6 : 0xff6b6b6b);
        primary = Colors.parse(a.get("primary"), 0xff03a9f4);
        border = Colors.parse(a.get("border"), dark ? 0x33ffffff : 0x22000000);
        card = Colors.parse(a.get("card"), dark ? 0xff1c1c1c : 0xffffffff);

        List<double[]> rows = new ArrayList<>();
        Object list = a.get("thresholds");
        if (list instanceof List) {
            for (Object row : (List<?>) list) {
                if (!(row instanceof Map)) continue;
                double v = HaMessages.num(((Map<?, ?>) row).get("value"));
                int c = Colors.parse(((Map<?, ?>) row).get("color"), 0);
                if (Double.isFinite(v) && c != 0) rows.add(new double[] {v, c});
            }
        }
        rows.sort((x, y) -> Double.compare(x[0], y[0]));
        if (rows.isEmpty()) {
            thresholdValues = DEFAULT_VALUES;
            thresholdColors = DEFAULT_COLORS;
        } else {
            thresholdValues = new double[rows.size()];
            thresholdColors = new int[rows.size()];
            for (int i = 0; i < rows.size(); i++) {
                thresholdValues[i] = rows.get(i)[0];
                thresholdColors[i] = (int) (long) rows.get(i)[1];
            }
        }
    }

    static ChartOptions from(Map<String, Object> args) { return new ChartOptions(args); }

    /** The price color for a value: the band it falls in, blended toward the next band's color. */
    int priceColor(double v) {
        double[] tv = thresholdValues;
        int[] tc = thresholdColors;
        if (!Double.isFinite(v)) return muted;
        int i = -1;
        while (i + 1 < tv.length && v >= tv[i + 1]) i++;
        if (i < 0) return tc[0];
        if (i >= tv.length - 1 || !blend || tv[i] < 0) return tc[i];
        return Colors.mix(tc[i], tc[i + 1], (v - tv[i]) / (tv[i + 1] - tv[i]));
    }

    private static Span span(Object v) {
        if ("today_tomorrow".equals(v)) return Span.TODAY_TOMORROW;
        if ("today".equals(v)) return Span.TODAY;
        if ("rolling".equals(v)) return Span.ROLLING;
        return Span.AUTO;
    }

    private static boolean bool(Object v, boolean fallback) {
        if (v instanceof Boolean) return (Boolean) v;
        if ("on".equals(v) || "true".equals(v)) return true;
        if ("off".equals(v) || "false".equals(v)) return false;
        return fallback;
    }
}
