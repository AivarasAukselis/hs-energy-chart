// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import java.util.Map;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Energy Price Chart: brings the Energy prices card for native dashboards. The card's template draws the header and
 * legend; this plugin fetches the data from Home Assistant and draws the chart into the card's texture.
 */
public final class EnergyChartPlugin implements KioskPlugin {
    static final String RENDERER = "chart";

    private EnergyHub hub;

    @Override public void start(PluginHost host, Map<String, Object> settings) {
        hub = new EnergyHub(host);
        hub.start();
        EnergyHub h = hub;
        host.publishCardRenderer(RENDERER, (surface, args) -> new ChartRenderer(h, surface, args));
    }

    @Override public void configure(Map<String, Object> settings) {
        // Every setting is on the card itself.
    }

    @Override public void execute(String command, Map<String, Object> arguments) {
        // No commands.
    }

    @Override public void onEvent(String event, Map<String, Object> payload) {
        if (hub != null) hub.onEvent(event, payload);
    }

    @Override public void stop() {
        if (hub != null) hub.stop();
        hub = null;
    }
}
