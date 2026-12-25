# Quotex Lens for Android — 0.2.0

A local-only Android screen-analysis prototype for chart observation and manual supervised learning. It does **not** connect to Quotex APIs, read account credentials, click the broker UI, or place trades.

## What this build contains

- Explicit Android MediaProjection consent before screen capture.
- User-calibrated chart region using screen percentages.
- Foreground capture service and movable floating status panel.
- Lightweight colored-candle cluster extraction from screen pixels.
- Eight normalized features describing recent candle direction, momentum, range and sequence.
- A local SQLite store for cycle samples and manually confirmed outcomes.
- On-device logistic-regression training after at least 100 labeled samples with at least 30 examples per class.
- A configurable cycle length (5–300 seconds), manual clock offset (±120 seconds), and confidence threshold (55–90%).
- A pre-cycle notification when the next aligned cycle is five seconds away.
- Directional hit-rate and Brier-score reporting for calls that passed the confidence threshold.
- CSV export of labeled training samples.

## Important operation notes

1. Install the debug APK on Android 8.0 or later.
2. Open the app and set the rectangle around the chart only. Include the candle bodies and wicks; exclude menus, toolbars and price labels as much as possible.
3. Save settings, allow overlay permission, then approve screen capture.
4. Keep Quotex visible in the captured display and make sure candle colors are distinctly green and red. Color parsing is heuristic and depends on the chart theme.
5. The cycle timer uses the phone's Unix clock plus the manually configured offset. A broker/server offset must be measured independently; the app cannot discover it from pixels.
6. Each pre-cycle event adds one pending feature sample. After that monitored candle has fully closed, press **ACTUAL: UP** or **ACTUAL: DOWN** to label the most recently completed pending cycle.
7. The model remains in collection mode until there are at least 100 labeled samples and at least 30 in each direction. More balanced samples from the same asset, chart theme, zoom and interval are strongly preferable.
8. CSV export is available for inspection and external analysis.

## Model and accuracy caveats

This is a small on-device logistic-regression classifier, not a deep neural network and not a market-data feed. The eight inputs are visual heuristics extracted from RGB screen pixels. It cannot reliably reconstruct precise OHLC data, volume, spread, price ticks, indicators or broker server time. Candles partially hidden by overlays, chart scaling changes, low contrast or nonstandard color themes can corrupt extraction.

The directional hit rate is computed only for stored calls that passed the configured confidence threshold. The Brier score measures the squared probability error for those calls (lower is better). These are retrospective measurements on the manually labeled data, not a guarantee of future performance. The initial prototype may have zero validated calls. Do not treat the output as financial advice or use it to risk real money.

## Build

The GitHub Actions workflow builds:

`gradle -p lens clean assembleDebug`

The APK is uploaded as the `QuotexLens-0.2.0-debug` artifact. Debug APKs are not Play Store releases and are not signed with a production signing key.
