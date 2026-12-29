# Q-LENS 21.0.0 — Independent Market Strategies

Q-LENS is an Android visual chart analyzer for the visible Quotex chart. It reads chart pixels through Android MediaProjection and displays its analysis in a movable floating window. It does not place trades and does not access official broker OHLC, order-book, payout, balance, or settlement data.

## One strategy per market regime

The market classifier is a dispatcher only. It never adds strategy votes or merges indicators. Exactly one standalone engine is selected for each analysis:

- **Clear trend → Moving Average only:** EMA20/EMA40 alignment, EMA20 slope, pullback to EMA20, and a continuation candle. Bollinger Bands are not calculated or consulted by this engine.
- **Stable range → Bollinger Bands only:** Bollinger(20, 2σ) outer-band rejection and re-entry confirmation. Moving averages are not calculated or consulted by this engine.
- **Transitional market → no strategy:** neither engine is run.
- **Abnormally high volatility → no strategy:** both engines are held until conditions stabilize.
- **Insufficient or invalid candle data → no signal.**

The selected strategy name is recorded independently. Paper outcomes and local calibration are stored separately under the MA and BB setup keys, so a result from one strategy cannot tune or score the other. The legacy BB/MA combined engine is not called by the live screen-analysis path.

## Local calibration

The app records paper outcomes only after the exact target M1 candle has been observed and validated from the screen. It keeps up to 30 resolved outcomes for each setup and pair, waits for at least 20 decisive outcomes before adapting, and adjusts only bounded entry thresholds. This is local outcome calibration, not a trained general-purpose AI model and not proof of predictive accuracy.

## Capture, visual history and memory bounds

- Target analysis cadence: about 300 ms (up to approximately 3.3 analyzed frames per second when the device can keep up).
- Capture dimension cap: 1024×2048 pixels; smaller device displays retain their native size.
- Android ImageReader queue: three image buffers; acquireLatestImage is used and each Image is closed after processing.
- Temporal visual history: three chart-only thumbnails, each capped at 420×760 and RGB_565. The cache is a fixed-size ring; the oldest bitmap is recycled when replaced and all snapshots are recycled when the session stops.
- Full-resolution screenshots are not retained in history. The analyzer continues to reuse its chart-region work buffers.

The higher sampling rate and temporal image comparison can improve tracking continuity, but they also increase processing and memory pressure. Android may still throttle the actual rate on a slower device.

## Start analysis

1. Open Quotex and select the asset and **M1** timeframe.
2. Open Q-LENS and grant Android screen-capture permission.
3. Grant overlay permission so the floating analysis window can remain above Quotex.
4. Start live analysis. Keep the chart and its UTC clock visible.
5. The app confirms the displayed pair, timeframe and UTC clock before publishing a signal.
6. Move, collapse or expand the floating window as needed. Stop analysis when finished.

## Signal safeguards

- Requires 40 completed M1 candles and a separately detected forming candle.
- Requires stable candle geometry, pair/timeframe confirmation and a synchronized visible UTC clock.
- Requires two matching directions from three recent reads before locking a signal.
- Keeps the minute-boundary publication gate.
- The displayed technical score is not a probability or a guarantee. SCAN means the selected engine has not found a qualified setup.

## Build

- Package: com.quotexauto.vision
- Version: 21.0.0 (versionCode 51)
- R8 and resource shrinking remain enabled.
- The packaged native libraries remain ARM64-only.
- GitHub Actions builds the APK and runs unit tests after each push.

## Limitations

OHLC values are inferred from screen pixels, not broker data. Zoom, scrolling, overlays, autoscaling, screenshot latency, or OCR errors can affect detection. The application does not execute trades. Validate it in a demo environment; paper outcomes are not a verified live win rate.
