// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import android.graphics.Canvas;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import javax.imageio.ImageIO;

/**
 * Renders the chart with made-up data into PNGs, through the AWT shim, so the design can be checked without a
 * kiosk. The header and legend around the chart only approximate what the card's template draws on the device.
 *
 * <p>Usage: Preview OUT_DIR
 */
public final class Preview {
    static final TimeZone AMS = TimeZone.getTimeZone("Europe/Amsterdam");
    static final float DENSITY = 2f;

    public static void main(String[] a) throws Exception {
        Locale.setDefault(Locale.UK);
        File out = new File(a.length > 0 ? a[0] : "preview-out");
        out.mkdirs();
        long winterNow = at(2026, 12, 9, 17, 52);
        long summerNow = at(2027, 5, 18, 13, 10);
        EnergySnapshot winter = winter(winterNow);
        EnergySnapshot summer = summer(summerNow);
        render(new File(out, "winter-step.png"), winter, args("step", "hour"), winterNow, Float.NaN, "Today & tomorrow");
        render(new File(out, "winter-tooltip.png"), winter, args("step", "hour"), winterNow, 0.70f, "Today & tomorrow");
        render(new File(out, "summer-step.png"), summer, args("step", "hour"), summerNow, Float.NaN, "Today & tomorrow");
        render(new File(out, "summer-marker.png"), summer, args("marker", "hour"), summerNow, Float.NaN, "Today & tomorrow");
        render(new File(out, "summer-native.png"), summer, args("step", "native"), summerNow, 0.30f, "Today & tomorrow");
        render(new File(out, "loading.png"), null, args("step", "hour"), winterNow, Float.NaN, "Today & tomorrow");
    }

    static Map<String, Object> args(String sell, String resolution) {
        Map<String, Object> m = new HashMap<>();
        m.put("buy", "sensor.general_house_solar_battery_import_price_forecast");
        m.put("sell", "sensor.general_house_solar_battery_export_price_forecast");
        m.put("forecast_today", "sensor.general_house_solcast_pv_forecast_forecast_today");
        m.put("forecast_tomorrow", "sensor.general_house_solcast_pv_forecast_forecast_tomorrow");
        m.put("pv", "sensor.general_house_solis_s6_eh3p_total_pv_power");
        m.put("span", "auto");
        m.put("resolution", resolution);
        m.put("sell_style", sell);
        m.put("sell_color", "#b388ffff");
        m.put("solar_color", "#ffd400ff");
        m.put("price_top", 40);
        // Flutter colors arrive as #rrggbbaa.
        m.put("text", "#e3e3e3ff");
        m.put("muted", "#9e9e9eff");
        m.put("primary", "#03a9f4ff");
        m.put("card", "#1c1c1cff");
        m.put("dark", true);
        return m;
    }

    static void render(File file, EnergySnapshot data, Map<String, Object> args, long now, float selectFraction,
                       String title) throws Exception {
        int cardW = 960, cardH = 640;
        BufferedImage img = new BufferedImage(cardW, cardH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0x111111));
        g.fillRect(0, 0, cardW, cardH);
        g.setColor(new Color(0x1c1c1c));
        g.fill(new RoundRectangle2D.Float(8, 8, cardW - 16, cardH - 16, 24, 24));
        ChartOptions o = ChartOptions.from(args);
        float pad = 16 * DENSITY;
        // Header, as the template draws it.
        g.setFont(new Font("Roboto", Font.PLAIN, (int) (16 * DENSITY)));
        g.setColor(new Color(0xe3e3e3));
        g.drawString(title, 8 + pad, 8 + pad + 12 * DENSITY);
        double buy = data == null ? Double.NaN : valueAt(data.buy, now);
        double sell = data == null ? Double.NaN : valueAt(data.sell, now);
        double kw = data == null ? Double.NaN : data.liveKw;
        float hx = cardW - 8 - pad, capBase = 8 + pad + 10 * DENSITY, valBase = capBase + 22 * DENSITY;
        hx = stat(g, hx, capBase, valBase, "Solar now", o.solarColor, Double.isNaN(kw) ? "–" : String.format(Locale.US, "%.1f", kw), "kW", 0xffe3e3e3);
        hx = stat(g, hx - 18 * DENSITY, capBase, valBase, "Sell now", sell < 0 ? 0xfff24949 : o.sellColor,
            Double.isNaN(sell) ? "–" : (sell < 0 ? "−€" : "€") + String.format(Locale.US, "%.2f", Math.abs(sell)), "/kWh",
            sell < 0 ? 0xfff24949 : 0xffe3e3e3);
        stat(g, hx - 18 * DENSITY, capBase, valBase, "Buy now", o.priceColor(buy),
            Double.isNaN(buy) ? "–" : String.format(Locale.US, "€%.2f", buy), "/kWh", 0xffe3e3e3);
        // Chart texture.
        int chartTop = (int) (8 + pad + 34 * DENSITY), chartBottom = (int) (cardH - 8 - pad - 22 * DENSITY);
        int chartLeft = (int) (8 + pad), chartRight = (int) (cardW - 8 - pad);
        BufferedImage tex = new BufferedImage(chartRight - chartLeft, chartBottom - chartTop, BufferedImage.TYPE_INT_ARGB);
        ChartModel model = new ChartModel(data, o, now, AMS);
        new ChartPainter().draw(new Canvas(tex), tex.getWidth(), tex.getHeight(), DENSITY, o, data, model,
            Float.isNaN(selectFraction) ? Float.NaN : selectFraction * tex.getWidth());
        g.drawImage(tex, chartLeft, chartTop, null);
        // Legend, as the template draws it.
        g.setFont(new Font("Roboto", Font.PLAIN, (int) (12 * DENSITY)));
        float lx = chartLeft + 4, ly = cardH - 8 - pad;
        lx = legend(g, lx, ly, "Buy price", o.priceColor(0.3), 0);
        lx = legend(g, lx, ly, "Sell price", o.sellColor, 1);
        lx = legend(g, lx, ly, "Forecast", 0xbfe3e3e3, 2);
        legend(g, lx, ly, "Solar", o.solarColor, 3);
        ImageIO.write(img, "png", file);
        System.out.println("Wrote " + file);
    }

    /** A caption with a color dot over a value and its unit, right-aligned at right; returns its left edge. */
    static float stat(Graphics2D g, float right, float capBase, float valBase, String caption, int dot, String value,
                      String unit, int valueColor) {
        Font cap = new Font("Roboto", Font.PLAIN, (int) (12 * DENSITY)), val = new Font("Roboto", Font.BOLD, (int) (17 * DENSITY));
        float capW = (float) g.getFontMetrics(cap).getStringBounds(caption, g).getWidth();
        float unitW = (float) g.getFontMetrics(cap).getStringBounds(unit, g).getWidth();
        float valW = (float) g.getFontMetrics(val).getStringBounds(value, g).getWidth();
        float d = 8 * DENSITY;
        g.setFont(cap);
        g.setColor(new Color(0x9e9e9e));
        g.drawString(caption, right - capW, capBase);
        g.setColor(new Color(dot, true));
        g.fill(new java.awt.geom.Ellipse2D.Float(right - capW - 5 * DENSITY - d, capBase - d - 1.5f * DENSITY, d, d));
        g.setColor(new Color(0x9e9e9e));
        g.drawString(unit, right - unitW, valBase);
        g.setFont(val);
        g.setColor(new Color(valueColor, true));
        g.drawString(value, right - unitW - 3 * DENSITY - valW, valBase);
        return right - Math.max(capW + 5 * DENSITY + d, unitW + 3 * DENSITY + valW);
    }

    static float legend(Graphics2D g, float x, float base, String label, int color, int kind) {
        g.setColor(new Color(color, true));
        float s = 14 * DENSITY, cy = base - 5 * DENSITY;
        if (kind == 0) {
            g.fill(new RoundRectangle2D.Float(x, cy - 5 * DENSITY, 10 * DENSITY, 10 * DENSITY, 4 * DENSITY, 4 * DENSITY));
            s = 10 * DENSITY;
        } else {
            float[] dash = kind == 2 ? new float[] {4 * DENSITY, 3 * DENSITY} : null;
            g.setStroke(dash == null ? new BasicStroke(2.2f * DENSITY, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)
                : new BasicStroke(1.6f * DENSITY, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, dash, 0));
            if (kind == 1) {
                java.awt.geom.Path2D.Float p = new java.awt.geom.Path2D.Float();
                p.moveTo(x, cy + 3 * DENSITY); p.lineTo(x + s / 2, cy + 3 * DENSITY); p.lineTo(x + s / 2, cy - 3 * DENSITY); p.lineTo(x + s, cy - 3 * DENSITY);
                g.draw(p);
            } else {
                g.draw(new Line2D.Float(x, cy, x + s, cy));
            }
        }
        g.setColor(new Color(0x9e9e9e));
        g.drawString(label, x + s + 6 * DENSITY, base);
        return x + s + 6 * DENSITY + (float) g.getFontMetrics().getStringBounds(label, g).getWidth() + 18 * DENSITY;
    }

    static double valueAt(Series s, long t) {
        for (int i = 0; i < s.size(); i++) if (s.start[i] <= t && t < s.end[i]) return s.value[i];
        return Double.NaN;
    }

    static long at(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(AMS);
        c.clear();
        c.set(y, mo - 1, d, h, mi);
        return c.getTimeInMillis();
    }

    /** December, with net metering: the sell price sits just under the buy price. Quarter-hour slots. */
    static EnergySnapshot winter(long now) {
        long day = ChartModel.startOfDay(now, AMS);
        List<double[]> buy = new ArrayList<>(), sell = new ArrayList<>(), fc = new ArrayList<>(), act = new ArrayList<>();
        double[] hourly = {0.366, 0.352, 0.338, 0.326, 0.322, 0.325, 0.334, 0.352, 0.360, 0.349, 0.341, 0.336,
            0.331, 0.338, 0.352, 0.370, 0.392, 0.401, 0.386, 0.372, 0.354, 0.347, 0.360, 0.355,
            0.336, 0.326, 0.318, 0.309, 0.312, 0.318, 0.333, 0.358, 0.381, 0.389, 0.372, 0.349,
            0.338, 0.335, 0.346, 0.359, 0.366, 0.369, 0.360, 0.350, 0.344, 0.336, 0.330, 0.326};
        for (int h = 0; h < 48; h++) {
            for (int q = 0; q < 4; q++) {
                long s = day + h * 3_600_000L + q * 900_000L;
                double v = hourly[h] + 0.006 * Math.sin(q + h);
                buy.add(new double[] {s, s + 900_000, v});
                sell.add(new double[] {s, s + 900_000, v - 0.0218});
            }
        }
        for (int k = 0; k < 96; k++) {
            long s = day + k * 1_800_000L;
            double hour = (k % 48) / 2.0 + 0.25;
            double peak = k < 48 ? 0.82 : 0.52;
            double v = hour < 8.5 || hour > 16.5 ? 0 : peak * Math.pow(Math.sin(Math.PI * (hour - 8.5) / 8), 2);
            fc.add(new double[] {s, s + 1_800_000, v});
        }
        for (long s = day; s + 300_000 <= now; s += 300_000) {
            double hour = (s - day) / 3_600_000.0;
            double v = hour < 8.7 || hour > 16.3 ? 0 : 1.1 * Math.pow(Math.sin(Math.PI * (hour - 8.7) / 7.6), 3)
                * (0.8 + 0.2 * Math.sin(hour * 7));
            act.add(new double[] {s, s + 300_000, Math.max(0, v)});
        }
        return new EnergySnapshot(Series.fromRows(buy, 900_000), Series.fromRows(sell, 900_000),
            Series.fromRows(fc, 1_800_000), Series.fromRows(act, 300_000), 0.0, now, null, true);
    }

    /** May 2027, no net metering: cheap, even negative, sell prices at midday. */
    static EnergySnapshot summer(long now) {
        long day = ChartModel.startOfDay(now, AMS);
        List<double[]> buy = new ArrayList<>(), sell = new ArrayList<>(), fc = new ArrayList<>(), act = new ArrayList<>();
        for (int h = 0; h < 48; h++) {
            double hour = h % 24;
            double spot = 0.095 + 0.05 * Math.cos((hour - 20) / 24 * 2 * Math.PI)
                - 0.13 * Math.max(0, Math.sin(Math.PI * (hour - 8) / 10)) * (h < 24 ? 1.0 : 0.7);
            for (int q = 0; q < 4; q++) {
                long s = day + h * 3_600_000L + q * 900_000L;
                double sp = spot + 0.008 * Math.sin(3 * q + h);
                buy.add(new double[] {s, s + 900_000, (sp + 0.0149 + 0.0880) * 1.21});
                sell.add(new double[] {s, s + 900_000, sp});
            }
        }
        for (int k = 0; k < 96; k++) {
            long s = day + k * 1_800_000L;
            double hour = (k % 48) / 2.0 + 0.25;
            double peak = k < 48 ? 6.1 : 4.4;
            double v = hour < 5.5 || hour > 21 ? 0 : peak * Math.pow(Math.sin(Math.PI * (hour - 5.5) / 15.5), 2);
            fc.add(new double[] {s, s + 1_800_000, v});
        }
        for (long s = day; s + 300_000 <= now; s += 300_000) {
            double hour = (s - day) / 3_600_000.0;
            double v = hour < 5.7 ? 0 : 5.6 * Math.pow(Math.sin(Math.PI * (hour - 5.7) / 15.2), 2) * (0.85 + 0.15 * Math.sin(hour * 5));
            act.add(new double[] {s, s + 300_000, Math.max(0, v)});
        }
        return new EnergySnapshot(Series.fromRows(buy, 900_000), Series.fromRows(sell, 900_000),
            Series.fromRows(fc, 1_800_000), Series.fromRows(act, 300_000), 5.32, now, null, true);
    }
}
