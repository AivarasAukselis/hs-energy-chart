// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package android.graphics;

/** Preview shim. */
public class DashPathEffect extends PathEffect {
    final float[] intervals;
    final float phase;
    public DashPathEffect(float[] intervals, float phase) { this.intervals = intervals.clone(); this.phase = phase; }
}
