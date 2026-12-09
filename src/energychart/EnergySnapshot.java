// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

/** What one source knows at a moment: price slots, solar forecast and production. Immutable, shared across threads. */
final class EnergySnapshot {
    static final EnergySnapshot EMPTY = new EnergySnapshot(Series.EMPTY, Series.EMPTY, Series.EMPTY, Series.EMPTY,
        Double.NaN, 0, null, false);

    /** Buy price per slot, EUR/kWh. */
    final Series buy;
    /** Sell (feed-in) price per slot, EUR/kWh. */
    final Series sell;
    /** Solar forecast, average kW per slot. */
    final Series forecast;
    /** Solar production, average kW per 5 minutes. */
    final Series actual;
    /** Solar power now in kW, or NaN. */
    final double liveKw;
    final long liveAt;
    /** Something the card should say instead of, or under, the chart. Null when all is well. */
    final String problem;
    /** True once the price template has answered at least once. */
    final boolean loaded;

    EnergySnapshot(Series buy, Series sell, Series forecast, Series actual, double liveKw, long liveAt,
                   String problem, boolean loaded) {
        this.buy = buy;
        this.sell = sell;
        this.forecast = forecast;
        this.actual = actual;
        this.liveKw = liveKw;
        this.liveAt = liveAt;
        this.problem = problem;
        this.loaded = loaded;
    }
}
