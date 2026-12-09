// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** ARGB color helpers without android.graphics, so the chart model also runs on a plain JVM. */
final class Colors {
    private Colors() {}

    private static final Map<String, Integer> NAMES = new HashMap<>();

    static {
        // Home Assistant's color names, as a card's color setting may store them.
        String[][] named = {
            {"red", "f44336"}, {"pink", "e91e63"}, {"purple", "926bc7"}, {"deep-purple", "6e41ab"},
            {"indigo", "3f51b5"}, {"blue", "2196f3"}, {"light-blue", "03a9f4"}, {"cyan", "00bcd4"},
            {"teal", "009688"}, {"green", "4caf50"}, {"light-green", "8bc34a"}, {"lime", "cddc39"},
            {"yellow", "ffeb3b"}, {"amber", "ffc107"}, {"orange", "ff9800"}, {"deep-orange", "ff6f22"},
            {"brown", "795548"}, {"grey", "9e9e9e"}, {"blue-grey", "607d8b"}, {"black", "000000"},
            {"white", "ffffff"},
        };
        for (String[] n : named) NAMES.put(n[0], 0xff000000 | Integer.parseInt(n[1], 16));
    }

    static int argb(int a, int r, int g, int b) { return (a & 255) << 24 | (r & 255) << 16 | (g & 255) << 8 | (b & 255); }

    static int alpha(int c) { return c >>> 24; }
    static int red(int c) { return c >> 16 & 255; }
    static int green(int c) { return c >> 8 & 255; }
    static int blue(int c) { return c & 255; }

    /** The color with its alpha scaled by f. */
    static int fade(int c, double f) {
        int a = (int) Math.round(alpha(c) * Math.max(0, Math.min(1, f)));
        return (c & 0x00ffffff) | a << 24;
    }

    /** The color with alpha set to a, 0 to 1. */
    static int withAlpha(int c, double a) {
        return (c & 0x00ffffff) | (int) Math.round(Math.max(0, Math.min(1, a)) * 255) << 24;
    }

    static int mix(int a, int b, double t) {
        t = Math.max(0, Math.min(1, t));
        return argb(
            (int) Math.round(alpha(a) + (alpha(b) - alpha(a)) * t),
            (int) Math.round(red(a) + (red(b) - red(a)) * t),
            (int) Math.round(green(a) + (green(b) - green(a)) * t),
            (int) Math.round(blue(a) + (blue(b) - blue(a)) * t));
    }

    /** Relative luminance, 0 to 1, for choosing dark or light text. */
    static double luminance(int c) {
        return (0.2126 * red(c) + 0.7152 * green(c) + 0.0722 * blue(c)) / 255.0;
    }

    /**
     * Parses what the template sends: Flutter colors arrive as #rrggbbaa, settings as #rrggbb or a color name.
     * Returns the fallback for anything else.
     */
    static int parse(Object value, int fallback) {
        if (value instanceof Number) return ((Number) value).intValue();
        if (!(value instanceof String)) return fallback;
        String s = ((String) value).trim().toLowerCase(Locale.ROOT);
        Integer named = NAMES.get(s.replace('_', '-').replace(' ', '-'));
        if (named != null) return named;
        if (s.startsWith("rgba(") || s.startsWith("rgb(")) return parseRgb(s, fallback);
        if (!s.startsWith("#")) return fallback;
        String h = s.substring(1);
        try {
            if (h.length() == 3) {
                int r = Integer.parseInt(h.substring(0, 1), 16) * 17, g = Integer.parseInt(h.substring(1, 2), 16) * 17,
                    b = Integer.parseInt(h.substring(2, 3), 16) * 17;
                return argb(255, r, g, b);
            }
            if (h.length() == 6) return 0xff000000 | Integer.parseInt(h, 16);
            if (h.length() == 8) {
                long v = Long.parseLong(h, 16);
                return (int) ((v & 0xff) << 24 | v >>> 8);
            }
        } catch (NumberFormatException ignored) {
            return fallback;
        }
        return fallback;
    }

    private static int parseRgb(String s, int fallback) {
        try {
            String[] p = s.substring(s.indexOf('(') + 1, s.indexOf(')')).split(",");
            int r = Integer.parseInt(p[0].trim()), g = Integer.parseInt(p[1].trim()), b = Integer.parseInt(p[2].trim());
            double a = p.length > 3 ? Double.parseDouble(p[3].trim()) : 1;
            return argb((int) Math.round(a * 255), r, g, b);
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
