# Energy Price Chart

A native dashboard card for [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite) that shows dynamic energy prices next to your solar production, for today and tomorrow:

- **Buy price** per hour as bars, colored by price
- **Sell (feed-in) price** as a step line, with the hours where feeding in *costs* money shaded red
- **Solar forecast** (Solcast) as a dashed line
- **Solar production** as a solid line, with a dot for the live value
- **Buy now, Sell now and Solar now** in the header, each with its unit

It is built for the price forecasts of [Solar & Battery Payback](https://github.com/AivarasAukselis/ha-solar-payback), and reads any sensor that keeps Predbat-style `raw_today` lists.

![Today and tomorrow in December, with net metering](docs/winter-step.png)

From 2027, once net metering (saldering) ends, the sell price drops well below the buy price and can go negative at midday:

![A sunny day in 2027](docs/summer-step.png)

The screenshots come from `tools/preview.py` with made-up data. On the kiosk the header and legend are native template blocks in your dashboard's skin.

## Reading the chart

| What | How it shows |
| --- | --- |
| Buy price | Bars, one per hour (or per published slot). Past hours are dimmed and the current hour is solid |
| Sell price | Lavender step line. Prices are flat per slot, so steps rather than a smoothed curve. Red shading below zero marks hours where feeding in costs money |
| Cheapest and dearest hour ahead | Value labels above those bars, counted from now on, not from the start of the day |
| Solar forecast | Dashed line on the kW axis (right) |
| Solar production | Solid line on the kW axis, with a dark outline so it stays readable over yellow and orange bars. The dot at the now line is the live reading |
| Days | Midnight is a dashed line, and its axis label is the weekday |
| Any hour | Tap or drag across the chart to see buy, sell, forecast and production for that hour. The box goes away 4 seconds after you let go |

The price axis (left) and the kW axis (right) share their zero line and grid lines, so a negative price never shifts the solar lines.

### Why the sell price is a line and not a second set of bars

Two bars per hour halves their width and makes 48 hours unreadable on a tablet. The sell price is also closely related to the buy price: today it sits just under it, and from 2027 it follows the spot price. A step line over the bars shows the gap between the two at a glance. If you prefer, set **Sell price** to **Marker in each bar**: a short lavender bar inside each price bar marks the sell price.

![Sell price as markers](docs/summer-marker.png)

## Requirements

- Kiosk Satellite 2026.12.10 or newer, with a **native dashboard**
- Home Assistant with:
  - **Solar & Battery Payback**: `sensor.…_import_price_forecast` and `sensor.…_export_price_forecast`
  - **Solcast PV Forecast**: `sensor.…_forecast_today` and `sensor.…_forecast_tomorrow`
  - A **PV power sensor** in W or kW, ideally with `state_class: measurement` so Home Assistant keeps statistics for it

## Installation

[![Install in Kiosk Satellite](https://kiosksatellite.com/img/badges/plugin-add.svg)](https://kiosksatellite.com/redirect/plugin/?repository=AivarasAukselis/hs-energy-chart)

The button opens the plugin's review in your Kiosk Satellite. Nothing installs until you choose **Trust and install**.

### Manual

1. Open **Settings > Plugin Manager** in Kiosk Satellite and turn on **Enable Plugins**.
2. Choose **Add plugin**, paste `https://github.com/AivarasAukselis/hs-energy-chart` and choose **Preview**.
3. Review the plugin, choose **Trust and install**, then turn it on.

Kiosk Satellite installs the latest stable [release](https://github.com/AivarasAukselis/hs-energy-chart/releases). A new version in `kiosk-satellite-plugin.json`, pushed to `main` with its section in [CHANGELOG.md](CHANGELOG.md), is published by the **Publish release** workflow; see [Releases](#releases).

### From a ZIP, for testing

Every push runs the **Test and build** workflow, which keeps the package as a ZIP artifact on the run's page under [Actions](https://github.com/AivarasAukselis/hs-energy-chart/actions). Download it, then use **Plugin Manager > Developer Tools > Install from ZIP**. A plugin installed from a ZIP cannot later be updated from GitHub without uninstalling it first.

### Add the card

Edit a native dashboard, choose **Add card** and pick **Energy prices** under Information. It takes the full width and 6 rows. The entity settings start with this installation's entity IDs, so check them once.

## Card settings

| Setting | Default | Meaning |
| --- | --- | --- |
| Title | Follows the time span | The card's heading |
| Buy price forecast | `sensor.general_house_solar_battery_import_price_forecast` | Sensor with a `raw_today` list. Tapping **Buy now** opens it |
| Sell price forecast | `sensor.general_house_solar_battery_export_price_forecast` | Same format, for the feed-in price |
| Solar forecast today / tomorrow | `sensor.general_house_solcast_pv_forecast_forecast_today` / `_tomorrow` | Solcast sensors with `detailedForecast` |
| Solar power | `sensor.general_house_solis_s6_eh3p_total_pv_power` | Live PV power, W or kW |
| Time span | Today, and tomorrow once known | Or: always today and tomorrow, today only, or the next 24 hours from 2 hours ago |
| Price bars | Hourly average | Or each slot as published, such as quarter hours |
| Sell price | Step line | Or a marker in each bar, or hidden |
| Sell price color / Solar color | Lavender / yellow | |
| Show solar forecast / production | On | |
| Label cheapest and dearest hour | On | |
| Dim past hours | On | |
| Show current values | On | The Buy now, Sell now and Solar now header |
| Show legend | On | |
| Price axis at least (cents) | 40 | The price axis always reaches this, so a cheap day doesn't look expensive. It grows when prices are higher |
| Blend colors between thresholds | On | Bars fade between the threshold colors, as ApexCharts' `color_threshold` does. A band that starts below zero stays one color |
| Price colors | Empty | Your own thresholds, lowest first. Empty uses: below 0 blue, 0 green, 0.15 light green, 0.20 yellow, 0.40 orange, 0.60 red (EUR/kWh) |

The card also has the usual **Actions**, **Visibility** and **Size** settings. Tapping a header value opens that entity.

**Buy now** and **Sell now** are the sensors' states: the price of the current slot. With hourly bars, the current bar and the tap-for-details box show the hour's average, which can differ by a cent when your supplier prices quarter hours.

## Where the data comes from

The plugin talks only to your own Home Assistant, through Kiosk Satellite's connection and token. It never sees the token and sends nothing anywhere else.

- **Prices and forecast**: one `render_template` subscription per set of entities. The template runs inside Home Assistant, reads `raw_today`, `raw_tomorrow`, `detailedForecast`, `prices` or `forecast` and sends back compact `[series, start, end, value]` rows. Home Assistant sends a new result whenever one of the sensors changes. The entity IDs are passed as template variables.
- **Solar production**: `recorder/statistics_during_period` with 5-minute means, converted to kW by Home Assistant, from midnight to now. It is refreshed every 5 minutes, only while a card is on screen. For a sensor without statistics it falls back to `history/history_during_period`, read in 3-hour parts.
- **Live solar power**: Kiosk Satellite's entity subscription for the PV sensor.

Cards with the same entities share one subscription. The plugin's page in Plugin Manager shows how many slots and points each source has, and the last problem if there is one.

## Troubleshooting

| The card says | Check |
| --- | --- |
| Loading prices… | The kiosk is connecting to Home Assistant, or the plugin is off |
| No price slots in sensor.… | The buy price entity exists but has no `raw_today` list. Pick the *forecast* sensor, not the current price |
| Template: … | Home Assistant could not render the template. The message says why |
| No production history for sensor.… | The PV sensor has no statistics and no history in the window |

If the chart area shows a solid black background on your kiosk instead of the card's color, the device does not composite transparent textures. Please open an issue with the device model.

## Development

```sh
python3 tools/test.py      # manifest checks and JVM tests (needs an Android platform jar)
python3 tools/preview.py   # renders the chart with made-up data into preview-out/
python3 tools/build.py     # builds dist/energy-price-chart-<version>.zip (needs Android build-tools)
```

`tools/preview.py` compiles the chart against a small `android.graphics` shim that draws with Java2D, so the design can be checked without a device or the Android SDK. Only the chart is real there. The header and legend in the PNGs approximate what the card's template draws.

| File | Role |
| --- | --- |
| `assets/cards/energy-prices.json` | The card's template: header, chart texture and legend |
| `src/energychart/EnergyHub.java` | Subscriptions and fetches, shared between cards |
| `src/energychart/ChartModel.java` | Window, hourly buckets, axes, extremes |
| `src/energychart/ChartPainter.java` | Draws the chart on an Android `Canvas` |
| `src/energychart/ChartRenderer.java` | The texture card renderer: frames, touch, the minute tick |

## Releases

1. Set the new `version` in `kiosk-satellite-plugin.json`, such as `1.2.0`.
2. Add `## v1.2.0 - date` to `CHANGELOG.md` with what changed. It becomes the release notes Kiosk Satellite shows before an update.
3. Push to `main`. **Publish release** runs the tests, builds the package, tags the commit `v1.2.0` and publishes the release with the manifest, ZIP and checksum. A push that keeps the version publishes nothing.

A release published by hand still works: **Release** (`build.yml`) builds and attaches the package to it.

## Author

Aivaras Aukselis ([@AivarasAukselis](https://github.com/AivarasAukselis)).

## License

Copyright 2026 Aivaras Aukselis. Licensed under the [Apache License 2.0](LICENSE).

The SDK interfaces in `sdk/` and most of the build tooling in `tools/` and `.github/workflows/` come from [Kiosk Satellite Plugins](https://github.com/jxlarrea/kiosk-satellite-plugins) by Xavier Larrea and Kiosk Satellite contributors, also under Apache-2.0. [NOTICE](NOTICE) lists each reused file and which ones were changed. The SDK interfaces are only compiled against and are not part of the plugin package.

This is an independent plugin for [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite), which has its own license. It is not affiliated with Kiosk Satellite, Home Assistant, Solcast or Solis.
