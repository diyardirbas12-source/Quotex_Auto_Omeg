# Q-LENS — Quotex Vision

Q-LENS is an Android screen-based chart reader. It processes user-approved screen frames locally and estimates RSI(14), EMA(9/21) and MACD(12/26/9) from visually detected candle positions.

## This version

- More tolerant red/green pixel classification based on channel dominance and saturation rather than a single exact RGB shade.
- Scaled chart search area with an adaptive vertical region estimated from the distribution of candle-colored pixels.
- Excludes the top banner and lower trade-control/overlay area from the candle scan.
- Filters candidates by candle-like width, vertical extent, body continuity and dominant candle color.
- Shows detected candles, closed candles, active columns, candidate groups, colored-pixel count, captured resolution, analysis region and last received frame time.
- A watchdog reports when Android stops delivering frames instead of leaving an old state looking live.
- Screen resize and ImageReader re-creation use the same frame-processing path.
- RSI, EMA and MACD update on each analyzed frame once enough closed candles are detected.

## Build

Open this branch in Android Studio or use the GitHub Actions workflow named **Q-Lens Android APK**. The debug APK is uploaded as a workflow artifact.

Branch: `quotex-vision-indicators`

## Setup

1. Install Q-LENS and grant its floating-window permission.
2. Open Quotex and display the 1-minute chart.
3. Return to Q-LENS and start live analysis.
4. Approve Android's screen-capture prompt. Choose the Quotex app window if Android offers that option.
5. Keep the chart visible. Zoom out enough to show at least 41 clearly rendered candles.
6. Read **LIVE CAPTURE DIAGNOSTICS**. The frame time should keep changing. If color pixels and groups remain zero, restart screen sharing and check that the captured source is the Quotex chart.

## What the diagnostics mean

- **Last frame received**: time of the most recent frame successfully delivered by Android.
- **Frames received**: count of frames delivered during the current session.
- **Color pixels**: number of pixels classified as red or green within the scan region.
- **Candidate groups**: horizontal colored-pixel groups considered as possible candles before shape filtering.
- **Detected candles**: candle-shaped groups accepted by the detector.
- **Closed candles**: detected candles used for indicator calculations; the rightmost candle is omitted because it is usually still forming.

The scan area is derived from the captured frame dimensions and the vertical distribution of colored pixels. The top banner and lower trade-control area are outside the search region. This is a visual heuristic, not semantic recognition of Quotex interface elements. Different themes, chart layouts, drawing tools, zoom levels, or screen-capture modes can still cause misses.

## Accuracy and safety limits

This is not a direct Quotex market-data integration. The app does not receive original OHLC values, exact asset prices, symbol metadata, or broker timestamps. Candle prices are approximated from screen coordinates, so calculated RSI, EMA and MACD are estimates and may differ materially from Quotex's own values.

The app never logs in to Quotex, never clicks Buy/Sell, and never places orders. UP/DOWN only means the coded indicator conditions agree; it does not establish a predictive edge or guarantee the next candle direction. Verify behavior on a demo account and do not rely on it for real-money decisions.
