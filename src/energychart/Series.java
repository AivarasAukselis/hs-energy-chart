// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Immutable time slots: slot i spans [start, end) in epoch milliseconds and holds value. Sorted by start. */
final class Series {
    static final Series EMPTY = new Series(new long[0], new long[0], new double[0]);

    final long[] start;
    final long[] end;
    final double[] value;

    Series(long[] start, long[] end, double[] value) {
        this.start = start;
        this.end = end;
        this.value = value;
    }

    int size() { return start.length; }

    boolean isEmpty() { return start.length == 0; }

    long lastEnd() { return start.length == 0 ? Long.MIN_VALUE : end[end.length - 1]; }

    /**
     * Builds a series from rows of {start ms, end ms or 0, value}. Rows are sorted, a repeated start keeps its first
     * row and a missing end becomes the next start, or the usual slot length for the last one.
     */
    static Series fromRows(List<double[]> rows, long fallbackLength) {
        if (rows.isEmpty()) return EMPTY;
        List<double[]> sorted = new ArrayList<>(rows);
        // Stable: the first row for a start wins.
        sorted.sort(Comparator.comparingDouble(r -> r[0]));
        List<double[]> unique = new ArrayList<>();
        for (double[] r : sorted) {
            if (!Double.isFinite(r[0]) || !Double.isFinite(r[2])) continue;
            if (!unique.isEmpty() && (long) unique.get(unique.size() - 1)[0] == (long) r[0]) continue;
            unique.add(r);
        }
        int n = unique.size();
        long[] s = new long[n], e = new long[n];
        double[] v = new double[n];
        long usual = usualLength(unique, fallbackLength);
        for (int k = 0; k < n; k++) {
            double[] r = unique.get(k);
            s[k] = (long) r[0];
            v[k] = r[2];
            long end = (long) r[1];
            if (end <= s[k]) {
                long next = k + 1 < n ? (long) unique.get(k + 1)[0] : Long.MAX_VALUE;
                end = next - s[k] <= usual * 2 ? next : s[k] + usual;
            }
            e[k] = end;
        }
        return new Series(s, e, v);
    }

    /** The most common gap between starts, which is the slot length when rows give no end. */
    private static long usualLength(List<double[]> rows, long fallback) {
        if (rows.size() < 2) return fallback;
        long[] gaps = new long[rows.size() - 1];
        for (int k = 1; k < rows.size(); k++) gaps[k - 1] = (long) rows.get(k)[0] - (long) rows.get(k - 1)[0];
        Arrays.sort(gaps);
        long best = fallback;
        int bestCount = 0;
        for (int a = 0; a < gaps.length; ) {
            int b = a;
            while (b < gaps.length && gaps[b] == gaps[a]) b++;
            if (b - a > bestCount && gaps[a] > 0) { bestCount = b - a; best = gaps[a]; }
            a = b;
        }
        return best;
    }
}
