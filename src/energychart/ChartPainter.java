// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Draws one frame of the chart: buy price bars, the sell price as a step line or markers, solar forecast and
 * production lines over a shared zero line, the now marker, the cheapest and dearest hours ahead and, while a finger
 * is on the chart, the values of the hour under it.
 */
final class ChartPainter {
    static final int NEGATIVE_EXPORT = 0xfff24949;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    // Per frame.
    private float dp, left, right, top, bottom, width;
    private ChartModel m;
    private ChartOptions o;

    ChartPainter() {
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeCap(Paint.Cap.ROUND);
    }

    /**
     * @param selectX the finger's x in pixels, or NaN
     */
    void draw(Canvas c, int width, int height, float density, ChartOptions options, EnergySnapshot data,
              ChartModel model, float selectX) {
        dp = density;
        o = options;
        m = model;
        float w = width, h = height;
        this.width = w;
        if (w < 40 * dp || h < 40 * dp) return;
        boolean kwAxis = o.showForecast || o.showActual;

        text.setTextSize(11 * dp);
        text.setTypeface(Typeface.DEFAULT);
        float leftW = 0;
        for (int i = -m.down; i <= m.up; i++) leftW = Math.max(leftW, text.measureText(price(i * m.priceStep, m.priceStep)));
        float rightW = 0;
        if (kwAxis) for (int i = 0; i <= m.up; i++) rightW = Math.max(rightW, text.measureText(kw(i * m.kwStep)));
        left = leftW + 6 * dp;
        right = w - (kwAxis ? rightW + 6 * dp : 4 * dp);
        top = 18 * dp;
        bottom = h - 18 * dp;

        grid(c, kwAxis);
        midnights(c);
        long[] selected = selection(selectX);
        if (selected != null) {
            fill.setColor(Colors.withAlpha(o.text, 0.08));
            c.drawRect(x(selected[0]), top, x(selected[1]), bottom, fill);
        }
        bars(c);
        sell(c);
        if (o.showForecast) forecast(c);
        if (o.showActual) actual(c);
        RectF pill = nowMarker(c);
        if (o.showExtremes) {
            extreme(c, m.dearest, pill);
            extreme(c, m.cheapest, pill);
        }
        xLabels(c);
        if (!m.hasData) {
            message(c, w, data == null || !data.loaded ? "Loading prices…"
                : data.problem != null ? data.problem : "No prices for this period");
        } else if (data != null && data.problem != null) {
            text.setTextSize(10 * dp);
            text.setTypeface(Typeface.DEFAULT);
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(o.muted);
            c.drawText(ellipsize(data.problem, right - left - 8 * dp), left + 4 * dp, bottom - 4 * dp, text);
        }
        if (selected != null) tooltip(c, selected);
    }

    // Axes.

    private float x(long t) { return left + (float) ((t - m.from) / (double) (m.to - m.from)) * (right - left); }

    private long time(float px) { return m.from + (long) ((px - left) / (right - left) * (m.to - m.from)); }

    private float yPrice(double v) {
        double lo = m.priceMin(), hi = m.priceMax();
        return bottom - (float) ((v - lo) / (hi - lo)) * (bottom - top);
    }

    private float yKw(double v) { return yPrice(v / m.kwStep * m.priceStep); }

    private void grid(Canvas c, boolean kwAxis) {
        stroke.setStrokeWidth(Math.max(1, dp * 0.75f));
        stroke.setPathEffect(new DashPathEffect(new float[] {3 * dp, 3 * dp}, 0));
        text.setTextSize(11 * dp);
        text.setTypeface(Typeface.DEFAULT);
        text.setColor(o.muted);
        for (int i = -m.down; i <= m.up; i++) {
            float y = yPrice(i * m.priceStep);
            if (i == 0) {
                stroke.setPathEffect(null);
                stroke.setColor(Colors.withAlpha(o.muted, 0.55));
            } else {
                stroke.setPathEffect(new DashPathEffect(new float[] {3 * dp, 3 * dp}, 0));
                stroke.setColor(Colors.withAlpha(o.muted, 0.22));
            }
            c.drawLine(left, y, right, y, stroke);
            float base = y + centerOffset(text);
            text.setTextAlign(Paint.Align.RIGHT);
            c.drawText(price(i * m.priceStep, m.priceStep), left - 5 * dp, base, text);
            if (kwAxis && i >= 0) {
                text.setTextAlign(Paint.Align.LEFT);
                c.drawText(kw(i * m.kwStep), right + 5 * dp, base, text);
            }
        }
        stroke.setPathEffect(null);
        text.setTextSize(10 * dp);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText("€/kWh", 0, top - 7 * dp, text);
        if (kwAxis) {
            text.setTextAlign(Paint.Align.RIGHT);
            c.drawText("kW", width, top - 7 * dp, text);
        }
    }

    private void midnights(Canvas c) {
        stroke.setStrokeWidth(Math.max(1, dp));
        stroke.setColor(Colors.withAlpha(o.muted, 0.45));
        stroke.setPathEffect(new DashPathEffect(new float[] {2 * dp, 3 * dp}, 0));
        for (long t : m.midnights) {
            float px = x(t);
            c.drawLine(px, top - 4 * dp, px, bottom, stroke);
        }
        stroke.setPathEffect(null);
    }

    private void xLabels(Canvas c) {
        text.setTextSize(11 * dp);
        text.setTypeface(Typeface.DEFAULT);
        float perHour = (right - left) / ((m.to - m.from) / (float) ChartModel.HOUR);
        float need = text.measureText("00:00") + 10 * dp;
        int step = 24;
        for (int s : new int[] {1, 2, 3, 4, 6, 8, 12, 24}) if (perHour * s >= need) { step = s; break; }
        SimpleDateFormat hour = format("HH:mm"), day = format("EEE");
        java.util.Calendar cal = java.util.Calendar.getInstance(m.zone);
        float base = bottom + 6 * dp - text.getFontMetrics().ascent;
        float lastRight = -1e9f;
        for (long t = ChartModel.floorHour(m.from, m.zone); t <= m.to; t += ChartModel.HOUR) {
            if (t < m.from) continue;
            cal.setTimeInMillis(t);
            int hourOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY);
            if (hourOfDay % step != 0) continue;
            boolean midnight = hourOfDay == 0;
            String label = midnight ? day.format(new Date(t)) : hour.format(new Date(t));
            text.setTypeface(midnight ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            text.setColor(midnight ? o.text : o.muted);
            float tw = text.measureText(label);
            float cx = Math.max(left + tw / 2 - 4 * dp, Math.min(right - tw / 2 + 4 * dp, x(t)));
            if (cx - tw / 2 < lastRight + 4 * dp) continue;
            text.setTextAlign(Paint.Align.CENTER);
            c.drawText(label, cx, base, text);
            lastRight = cx + tw / 2;
        }
        text.setTypeface(Typeface.DEFAULT);
    }

    // Series.

    private void bars(Canvas c) {
        float zero = yPrice(0);
        for (int i = 0; i < m.buy.size(); i++) {
            ChartModel.Slot s = m.buy.get(i);
            float x0 = x(s.start), x1 = x(s.end);
            boolean narrow = x1 - x0 < 4 * dp;
            if (narrow) {
                // Dense slots: whole pixels and square ends, so neighbours meet without seams.
                x0 = (float) Math.floor(x0);
                x1 = Math.max(x0 + 1, (float) Math.floor(x1));
            }
            float gap = narrow ? 0 : Math.min(0.14f * (x1 - x0), 3 * dp);
            float y = yPrice(s.value);
            double alpha = i == m.current ? 0.95 : s.end <= m.now ? (o.dimPast ? 0.25 : 0.5) : 0.5;
            fill.setColor(Colors.fade(o.priceColor(s.value), alpha));
            rect.set(x0 + gap / 2, Math.min(y, zero), x1 - gap / 2, Math.max(y, zero));
            if (rect.bottom - rect.top < 1) rect.top = rect.bottom - 1;
            if (narrow) {
                c.drawRect(rect.left, rect.top, rect.right, rect.bottom, fill);
            } else {
                float r = Math.min(2 * dp, (rect.right - rect.left) / 2);
                c.drawRoundRect(rect, r, r, fill);
            }
        }
    }

    private void sell(Canvas c) {
        if (m.sell.isEmpty()) return;
        float zero = yPrice(0);
        // Hours where feeding in costs money.
        fill.setColor(Colors.withAlpha(NEGATIVE_EXPORT, 0.22));
        for (ChartModel.Slot s : m.sell) {
            if (s.value < 0) c.drawRect(x(s.start), zero, x(s.end), yPrice(s.value), fill);
        }
        if (o.sellStyle == ChartOptions.SellStyle.MARKER) {
            float half = 1.25f * dp;
            for (ChartModel.Slot s : m.sell) {
                float x0 = x(s.start), x1 = x(s.end), inset = Math.min(0.14f * (x1 - x0), 3 * dp) / 2;
                float y = yPrice(s.value);
                fill.setColor(Colors.withAlpha(o.card, 0.8));
                c.drawRect(x0 + inset - dp, y - half - dp, x1 - inset + dp, y + half + dp, fill);
                fill.setColor(fadeIfPast(o.sellColor, s));
                c.drawRect(x0 + inset, y - half, x1 - inset, y + half, fill);
            }
            return;
        }
        path.reset();
        long prevEnd = Long.MIN_VALUE;
        for (ChartModel.Slot s : m.sell) {
            float y = yPrice(s.value);
            if (s.start != prevEnd) path.moveTo(x(s.start), y);
            else path.lineTo(x(s.start), y);
            path.lineTo(x(s.end), y);
            prevEnd = s.end;
        }
        halo(c, path, 2 * dp);
        stroke.setStrokeCap(Paint.Cap.BUTT);
        stroke.setStrokeJoin(Paint.Join.MITER);
        stroke.setColor(o.sellColor);
        stroke.setStrokeWidth(2 * dp);
        c.drawPath(path, stroke);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    private int fadeIfPast(int color, ChartModel.Slot s) {
        return s.end <= m.now && o.dimPast ? Colors.fade(color, 0.55) : color;
    }

    private void forecast(Canvas c) {
        int color = Colors.withAlpha(o.text, 0.75);
        for (List<float[]> run : runs(m.forecast)) {
            curve(run, true);
            fill.setColor(Colors.withAlpha(o.text, 0.07));
            c.drawPath(path, fill);
            curve(run, false);
            stroke.setColor(color);
            stroke.setStrokeWidth(1.6f * dp);
            stroke.setPathEffect(new DashPathEffect(new float[] {5 * dp, 4 * dp}, 0));
            c.drawPath(path, stroke);
            stroke.setPathEffect(null);
        }
    }

    private void actual(Canvas c) {
        for (List<float[]> run : runs(m.actual)) {
            curve(run, true);
            fill.setColor(Colors.fade(o.solarColor, 0.14));
            c.drawPath(path, fill);
            curve(run, false);
            halo(c, path, 2.6f * dp);
            stroke.setColor(o.solarColor);
            stroke.setStrokeWidth(2.6f * dp);
            c.drawPath(path, stroke);
        }
        if (Double.isFinite(m.liveKw) && m.now >= m.from && m.now < m.to) {
            float cx = x(m.now), cy = yKw(m.liveKw);
            fill.setColor(Colors.withAlpha(o.card, 0.9));
            c.drawCircle(cx, cy, 5.5f * dp, fill);
            fill.setColor(o.solarColor);
            c.drawCircle(cx, cy, 3.8f * dp, fill);
        }
    }

    /** A soft outline in the card's color under a line, so it stands out over bars of any color. */
    private void halo(Canvas c, Path p, float width) {
        stroke.setColor(Colors.withAlpha(o.card, 0.75));
        stroke.setStrokeWidth(width + 3 * dp);
        c.drawPath(p, stroke);
    }

    /** Contiguous stretches of a line, in pixels. A missing bucket breaks the line. */
    private List<List<float[]>> runs(List<ChartModel.Slot> slots) {
        List<List<float[]>> out = new ArrayList<>();
        List<float[]> run = null;
        long prevEnd = Long.MIN_VALUE;
        for (ChartModel.Slot s : slots) {
            if (run == null || s.start != prevEnd) {
                run = new ArrayList<>();
                out.add(run);
            }
            run.add(new float[] {x(s.x), yKw(Math.max(0, s.value))});
            prevEnd = s.end;
        }
        return out;
    }

    /** A monotone cubic through the points (Fritsch-Carlson): smooth, without overshooting below zero. */
    private void curve(List<float[]> pts, boolean area) {
        path.reset();
        int n = pts.size();
        if (n == 0) return;
        float zero = yKw(0);
        if (n == 1) {
            float[] p = pts.get(0);
            path.moveTo(p[0] - 2 * dp, p[1]);
            path.lineTo(p[0] + 2 * dp, p[1]);
            if (area) { path.lineTo(p[0] + 2 * dp, zero); path.lineTo(p[0] - 2 * dp, zero); path.close(); }
            return;
        }
        float[] d = new float[n - 1], t = new float[n];
        for (int k = 0; k < n - 1; k++) {
            float dx = pts.get(k + 1)[0] - pts.get(k)[0];
            d[k] = dx == 0 ? 0 : (pts.get(k + 1)[1] - pts.get(k)[1]) / dx;
        }
        t[0] = d[0];
        t[n - 1] = d[n - 2];
        for (int k = 1; k < n - 1; k++) t[k] = d[k - 1] * d[k] <= 0 ? 0 : (d[k - 1] + d[k]) / 2;
        for (int k = 0; k < n - 1; k++) {
            if (d[k] == 0) { t[k] = 0; t[k + 1] = 0; continue; }
            float a = t[k] / d[k], b = t[k + 1] / d[k], s = a * a + b * b;
            if (s > 9) {
                float f = (float) (3 / Math.sqrt(s));
                t[k] = f * a * d[k];
                t[k + 1] = f * b * d[k];
            }
        }
        path.moveTo(pts.get(0)[0], pts.get(0)[1]);
        for (int k = 0; k < n - 1; k++) {
            float[] p = pts.get(k), q = pts.get(k + 1);
            float hx = (q[0] - p[0]) / 3;
            path.cubicTo(p[0] + hx, p[1] + t[k] * hx, q[0] - hx, q[1] - t[k + 1] * hx, q[0], q[1]);
        }
        if (area) {
            path.lineTo(pts.get(n - 1)[0], zero);
            path.lineTo(pts.get(0)[0], zero);
            path.close();
        }
    }

    // Markers.

    /** The now line with its label on top. Returns the label's box, or null when now is outside the window. */
    private RectF nowMarker(Canvas c) {
        if (m.now < m.from || m.now >= m.to) return null;
        float px = x(m.now);
        stroke.setColor(o.primary);
        stroke.setStrokeWidth(1.5f * dp);
        c.drawLine(px, top - 2 * dp, px, bottom, stroke);
        text.setTextSize(10 * dp);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        String label = "Now";
        float tw = text.measureText(label), pw = tw + 10 * dp, ph = 15 * dp;
        float l = Math.max(0, Math.min(right + 6 * dp - pw, px - pw / 2));
        RectF box = new RectF(l, 1 * dp, l + pw, 1 * dp + ph);
        fill.setColor(o.primary);
        c.drawRoundRect(box, ph / 2, ph / 2, fill);
        text.setColor(Colors.luminance(o.primary) > 0.6 ? 0xff111111 : 0xffffffff);
        text.setTextAlign(Paint.Align.CENTER);
        c.drawText(label, box.left + pw / 2, box.top + ph / 2 + centerOffset(text), text);
        text.setTypeface(Typeface.DEFAULT);
        return box;
    }

    /** A value label above one of the bars ahead, kept clear of the now label. */
    private void extreme(Canvas c, int index, RectF avoid) {
        if (index < 0) return;
        ChartModel.Slot s = m.buy.get(index);
        int color = o.priceColor(s.value);
        text.setTextSize(10 * dp);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        String label = String.format(Locale.US, "%.2f", s.value);
        float tw = text.measureText(label), cw = tw + 8 * dp, ch = 15 * dp;
        float cx = (x(s.start) + x(s.end)) / 2;
        float l = Math.max(left - 4 * dp, Math.min(right + 4 * dp - cw, cx - cw / 2));
        float t = Math.max(1 * dp, yPrice(Math.max(0, s.value)) - 4 * dp - ch);
        if (avoid != null && l < avoid.right + 2 * dp && l + cw > avoid.left - 2 * dp && t < avoid.bottom + 2 * dp) {
            // Beside the now label, on the side with room.
            l = avoid.right + 3 * dp + cw <= right + 4 * dp ? avoid.right + 3 * dp : avoid.left - 3 * dp - cw;
        }
        rect.set(l, t, l + cw, t + ch);
        fill.setColor(Colors.withAlpha(o.card, 0.85));
        c.drawRoundRect(new RectF(rect.left - dp, rect.top - dp, rect.right + dp, rect.bottom + dp), 5 * dp, 5 * dp, fill);
        fill.setColor(Colors.withAlpha(color, 1));
        c.drawRoundRect(rect, 4 * dp, 4 * dp, fill);
        text.setColor(Colors.luminance(color) > 0.55 ? 0xff151515 : 0xffffffff);
        text.setTextAlign(Paint.Align.CENTER);
        c.drawText(label, rect.left + cw / 2, rect.top + ch / 2 + centerOffset(text), text);
        text.setTypeface(Typeface.DEFAULT);
    }

    // Touch.

    /** The bucket under the finger: a buy bar, or the hour (or quarter hour) there. */
    private long[] selection(float selectX) {
        if (Float.isNaN(selectX)) return null;
        float px = Math.max(left, Math.min(right - 1, selectX));
        long t = time(px);
        int i = m.buyAt(t);
        if (i >= 0) return new long[] {m.buy.get(i).start, m.buy.get(i).end, t};
        long len = o.hourly ? ChartModel.HOUR : 15 * 60_000L;
        long s = ChartModel.floorTo(t, len, m.zone);
        return new long[] {s, s + len, t};
    }

    private void tooltip(Canvas c, long[] sel) {
        long t = sel[2];
        List<String[]> rows = new ArrayList<>();
        List<Integer> swatches = new ArrayList<>();
        ChartModel.Slot b = ChartModel.at(m.buy, t), s = ChartModel.at(m.sell, t);
        ChartModel.Slot f = ChartModel.at(m.forecast, t), a = ChartModel.at(m.actual, t);
        if (b != null) { rows.add(new String[] {"Buy", String.format(Locale.US, "%.3f €/kWh", b.value)}); swatches.add(o.priceColor(b.value)); }
        if (s != null) { rows.add(new String[] {"Sell", String.format(Locale.US, "%.3f €/kWh", s.value)}); swatches.add(s.value < 0 ? NEGATIVE_EXPORT : o.sellColor); }
        if (f != null) { rows.add(new String[] {"Forecast", String.format(Locale.US, "%.2f kW", f.value)}); swatches.add(Colors.withAlpha(o.text, 0.75)); }
        if (a != null) { rows.add(new String[] {"Solar", String.format(Locale.US, "%.2f kW", a.value)}); swatches.add(o.solarColor); }
        SimpleDateFormat day = format("EEE HH:mm"), hour = format("HH:mm");
        String title = day.format(new Date(sel[0])) + "–" + hour.format(new Date(sel[1]));
        if (rows.isEmpty()) rows.add(new String[] {"No data", ""});

        float pad = 8 * dp, rowH = 17 * dp, sw = 8 * dp;
        text.setTextSize(12 * dp);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        float width = text.measureText(title);
        text.setTypeface(Typeface.DEFAULT);
        float labelW = 0, valueW = 0;
        for (String[] r : rows) { labelW = Math.max(labelW, text.measureText(r[0])); valueW = Math.max(valueW, text.measureText(r[1])); }
        width = Math.max(width, sw + 6 * dp + labelW + 12 * dp + valueW) + 2 * pad;
        float height = pad * 2 + rowH * (rows.size() + 1) - 2 * dp;
        float bl = x(sel[0]), br = x(sel[1]);
        float l = br + 8 * dp;
        if (l + width > right) l = bl - 8 * dp - width;
        if (l < 0) l = Math.max(0, Math.min(right - width, (bl + br) / 2 - width / 2));
        float tp = top + 2 * dp;
        RectF box = new RectF(l, tp, l + width, tp + height);
        int bg = o.dark ? Colors.mix(0xff202124, o.card, Colors.alpha(o.card) / 255.0) : Colors.mix(0xffffffff, o.card, Colors.alpha(o.card) / 255.0);
        fill.setColor(Colors.withAlpha(bg, 0.96));
        c.drawRoundRect(box, 8 * dp, 8 * dp, fill);
        stroke.setColor(Colors.withAlpha(o.muted, 0.35));
        stroke.setStrokeWidth(Math.max(1, dp * 0.75f));
        c.drawRoundRect(box, 8 * dp, 8 * dp, stroke);

        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setColor(o.text);
        float y = tp + pad + rowH / 2 - 1 * dp;
        c.drawText(title, l + pad, y + centerOffset(text), text);
        text.setTypeface(Typeface.DEFAULT);
        for (int k = 0; k < rows.size(); k++) {
            y += rowH;
            if (k < swatches.size()) {
                fill.setColor(swatches.get(k));
                rect.set(l + pad, y - sw / 2, l + pad + sw, y + sw / 2);
                c.drawRoundRect(rect, 2 * dp, 2 * dp, fill);
            }
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(o.muted);
            c.drawText(rows.get(k)[0], l + pad + sw + 6 * dp, y + centerOffset(text), text);
            text.setTextAlign(Paint.Align.RIGHT);
            text.setColor(o.text);
            c.drawText(rows.get(k)[1], l + width - pad, y + centerOffset(text), text);
        }
    }

    private void message(Canvas c, float w, String message) {
        text.setTextSize(13 * dp);
        text.setTypeface(Typeface.DEFAULT);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(o.muted);
        c.drawText(ellipsize(message, right - left - 16 * dp), (left + right) / 2, (top + bottom) / 2 + centerOffset(text), text);
    }

    // Text.

    private String ellipsize(String s, float max) {
        if (text.measureText(s) <= max) return s;
        String e = s;
        while (e.length() > 1 && text.measureText(e + "…") > max) e = e.substring(0, e.length() - 1);
        return e + "…";
    }

    private static float centerOffset(Paint p) {
        Paint.FontMetrics fm = p.getFontMetrics();
        return -(fm.ascent + fm.descent) / 2;
    }

    private SimpleDateFormat format(String pattern) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.getDefault());
        f.setTimeZone(m.zone);
        return f;
    }

    static String price(double v, double step) {
        if (Math.abs(v) < 1e-9) v = 0;
        return String.format(Locale.US, step < 0.01 ? "%.3f" : "%.2f", v);
    }

    static String kw(double v) {
        if (Math.abs(v - Math.round(v)) < 1e-6) return String.valueOf(Math.round(v));
        String s = String.format(Locale.US, "%.2f", v);
        return s.endsWith("0") ? s.substring(0, s.length() - 1) : s;
    }
}
