// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * What the chart shows for one card at one moment, in time and value units: the window, the bars and lines in it,
 * and two value axes that share their zero line and grid. No drawing here, so it is tested on a plain JVM.
 */
final class ChartModel {
    static final long HOUR = 3_600_000L;

    /** A bar or a line's bucket: [start, end) with a value. */
    static final class Slot {
        final long start, end;
        final double value;
        /** Where a line point sits: the middle of the part of the bucket that has data. */
        final long x;

        Slot(long start, long end, double value, long x) {
            this.start = start;
            this.end = end;
            this.value = value;
            this.x = x;
        }
    }

    final long now;
    final long from, to;
    final TimeZone zone;
    final List<Slot> buy, sell, forecast, actual;
    final double liveKw;
    /** Price axis: from -down to up steps of priceStep. The kW axis shares the steps with kwStep. */
    final double priceStep, kwStep;
    final int down, up;
    /** The bar under now, and the cheapest and dearest from now on, or -1. */
    final int current, cheapest, dearest;
    /** Local midnights inside the window. */
    final List<Long> midnights = new ArrayList<>();
    final boolean hasData;

    ChartModel(EnergySnapshot data, ChartOptions o, long now, TimeZone zone) {
        this.now = now;
        this.zone = zone;
        EnergySnapshot d = data == null ? EnergySnapshot.EMPTY : data;
        long midnight = startOfDay(now, zone);
        long tomorrow = addDays(midnight, 1, zone);
        ChartOptions.Span span = o.span;
        if (span == ChartOptions.Span.AUTO) {
            boolean known = d.buy.size() > 0 && d.buy.lastEnd() > tomorrow + HOUR;
            span = known ? ChartOptions.Span.TODAY_TOMORROW : ChartOptions.Span.TODAY;
        }
        switch (span) {
            case TODAY:
                from = midnight;
                to = tomorrow;
                break;
            case ROLLING:
                from = floorHour(now, zone) - 2 * HOUR;
                to = from + 24 * HOUR;
                break;
            default:
                from = midnight;
                to = addDays(midnight, 2, zone);
        }
        for (long m = tomorrow; m < to; m = addDays(m, 1, zone)) if (m > from) midnights.add(m);
        if (from < midnight && midnight < to) midnights.add(0, midnight);

        buy = bucket(d.buy, o.hourly ? HOUR : 0, Long.MAX_VALUE);
        sell = o.sellStyle == ChartOptions.SellStyle.OFF ? new ArrayList<>() : bucket(d.sell, o.hourly ? HOUR : 0, Long.MAX_VALUE);
        forecast = o.showForecast ? bucket(d.forecast, o.hourly ? HOUR : 0, Long.MAX_VALUE) : new ArrayList<>();
        actual = o.showActual ? bucket(d.actual, o.hourly ? HOUR : 15 * 60_000L, now) : new ArrayList<>();
        liveKw = o.showActual && Double.isFinite(d.liveKw) && now - d.liveAt < 15 * 60_000L ? d.liveKw : Double.NaN;
        hasData = !buy.isEmpty() || !sell.isEmpty() || !forecast.isEmpty() || !actual.isEmpty();

        // Value axes.
        double lo = 0, hi = Math.max(o.priceTop, 0.0);
        for (Slot s : buy) { lo = Math.min(lo, s.value); hi = Math.max(hi, s.value); }
        for (Slot s : sell) { lo = Math.min(lo, s.value); hi = Math.max(hi, s.value); }
        if (hi <= 0 && lo >= 0) hi = 0.1;
        double step = 0;
        int u = 1, dn = 0;
        for (double candidate : ladder((hi - lo) / 6, new double[] {1, 2, 2.5, 5})) {
            u = (int) Math.ceil(hi / candidate - 1e-9);
            dn = lo < 0 ? (int) Math.ceil(-lo / candidate - 1e-9) : 0;
            step = candidate;
            if (u + dn <= 5) break;
        }
        priceStep = step;
        up = Math.max(1, u);
        down = dn;
        double kw = 1;
        for (Slot s : forecast) kw = Math.max(kw, s.value);
        for (Slot s : actual) kw = Math.max(kw, s.value);
        if (Double.isFinite(liveKw)) kw = Math.max(kw, liveKw);
        double k = 0;
        for (double candidate : ladder(kw / up / 1.5, new double[] {1, 1.2, 1.5, 2, 2.5, 3, 4, 5, 6, 8})) {
            k = candidate;
            if (candidate * up >= kw - 1e-9) break;
        }
        kwStep = k;

        // Where now is, and the extremes still ahead.
        int cur = -1, lowI = -1, highI = -1;
        for (int i = 0; i < buy.size(); i++) {
            Slot s = buy.get(i);
            if (s.start <= now && now < s.end) cur = i;
            if (s.end <= now) continue;
            if (lowI < 0 || s.value < buy.get(lowI).value) lowI = i;
            if (highI < 0 || s.value > buy.get(highI).value) highI = i;
        }
        current = cur;
        cheapest = lowI;
        dearest = highI >= 0 && lowI >= 0 && buy.get(highI).value - buy.get(lowI).value < 0.005 ? -1 : highI;
    }

    double priceMin() { return -down * priceStep; }
    double priceMax() { return up * priceStep; }
    double kwMax() { return up * kwStep; }

    /** Index of the bar under a time, or -1. */
    int buyAt(long t) {
        for (int i = 0; i < buy.size(); i++) if (buy.get(i).start <= t && t < buy.get(i).end) return i;
        return -1;
    }

    static Slot at(List<Slot> slots, long t) {
        for (Slot s : slots) if (s.start <= t && t < s.end) return s;
        return null;
    }

    /**
     * Slots inside the window. With a bucket length, slots are averaged per local bucket, weighted by their length;
     * without one they are kept as published. Data ends at the limit, such as now for production.
     */
    private List<Slot> bucket(Series s, long length, long limit) {
        List<Slot> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        if (length <= 0) {
            for (int i = 0; i < s.size(); i++) {
                if (s.end[i] <= from || s.start[i] >= to) continue;
                long end = Math.min(s.end[i], limit);
                out.add(new Slot(s.start[i], s.end[i], s.value[i], (s.start[i] + Math.max(s.start[i], end)) / 2));
            }
            return out;
        }
        long b0 = Long.MIN_VALUE, dataEnd = 0;
        double sum = 0, weight = 0;
        for (int i = 0; i < s.size(); i++) {
            if (s.end[i] <= from || s.start[i] >= to) continue;
            long b = floorTo(s.start[i], length, zone);
            if (b != b0) {
                if (weight > 0) out.add(slot(b0, length, sum / weight, dataEnd));
                b0 = b;
                sum = 0;
                weight = 0;
                dataEnd = 0;
            }
            double w = Math.max(1, Math.min(s.end[i], b + length) - s.start[i]);
            sum += s.value[i] * w;
            weight += w;
            dataEnd = Math.max(dataEnd, Math.min(s.end[i], limit));
        }
        if (weight > 0) out.add(slot(b0, length, sum / weight, dataEnd));
        return out;
    }

    private static Slot slot(long b, long length, double value, long dataEnd) {
        long end = b + length;
        long covered = Math.max(b, Math.min(end, dataEnd));
        return new Slot(b, end, value, covered >= end ? b + length / 2 : (b + covered) / 2);
    }

    /** Nice steps from a rough size up: 1, 2, 2.5, 5, 10, 20... times a power of ten. */
    static List<Double> ladder(double rough, double[] mantissas) {
        List<Double> out = new ArrayList<>();
        double r = rough > 0 && Double.isFinite(rough) ? rough : 0.01;
        double p = Math.pow(10, Math.floor(Math.log10(r)));
        for (int k = 0; k < 4; k++, p *= 10) {
            for (double m : mantissas) if (m * p >= r * 0.999) out.add(m * p);
        }
        return out;
    }

    static long startOfDay(long t, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(t);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static long addDays(long t, int days, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(t);
        c.add(Calendar.DAY_OF_MONTH, days);
        return c.getTimeInMillis();
    }

    static long floorHour(long t, TimeZone zone) { return floorTo(t, HOUR, zone); }

    /** Floors to a local bucket boundary, so half-hour time zones get their own whole hours. */
    static long floorTo(long t, long length, TimeZone zone) {
        long offset = zone.getOffset(t);
        return Math.floorDiv(t + offset, length) * length - offset;
    }
}
