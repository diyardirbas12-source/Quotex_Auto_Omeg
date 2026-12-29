# Q-LENS 22.0.0 — Three Independent Quotex Strategies

This is a separately installable Android build for analyzing the visible Quotex chart. Its Android application ID is `com.quotexauto.visionalligator`, different from the earlier `com.quotexauto.vision` package. Both apps can remain installed with separate Android app data.

## Automatic market selection — exactly one engine

The router classifies the visible M1 candles and dispatches a single independent strategy. It never combines their signals or counts votes across engines:

- **Mature, efficient trend with at least 50 closed M1 candles → Alligator:** SMMA(13/8/5), Awesome Oscillator(5/34), RSI(14), pullback, two-candle structure breakout, ATR and candle-close confirmation. Minimum technical score 76/100; local paper calibration can only raise this floor.
- **Clear but less mature trend → EMA20/EMA40:** trend alignment, EMA20 slope, pullback to EMA20 and continuation candle. Requires 40 closed M1 candles.
- **Stable range → Bollinger(20, 2σ):** outer-band rejection and return confirmation. Requires 40 closed M1 candles.
- **Transitional / unstable market → no strategy.** No signal is forced.
- **Abnormally high volatility or invalid visual OHLC → no strategy.**

The Alligator engine is not executed alongside EMA or Bollinger. The regime router selects one engine before evaluation. The chosen strategy name is shown in the live panel and stored with every paper signal.

## Independent calibration

The three setup keys are separate by strategy and asset: MA, Bollinger and Alligator. Resolved paper outcomes for one engine cannot tune another engine. Calibration uses up to 30 recent target-candle outcomes per strategy/asset and starts adaptation only after 20 decisive outcomes. For Alligator, adaptation can tighten its minimum score but cannot lower its 76/100 baseline. The Alligator directional model uses fixed baseline weights; it does not reuse the MA/Bollinger weights.

## Quotex integration and operation

1. Open Quotex and choose the asset.
2. Set the chart timeframe to **M1**.
3. Keep the chart candles and the visible UTC clock unobstructed.
4. Open this Q-LENS build, grant screen-capture and overlay permissions, and start analysis.
5. The app reads the chart through Android MediaProjection, verifies the visible asset/timeframe, aligns the M1 candle with the Quotex UTC clock, and shows the selected engine in its floating panel.
6. It does not place or manage orders. Use demo testing before relying on any output.

This is visual-screen integration, not a direct broker API connection. Chart pixels are reconstructed into candle geometry; it does not receive authoritative broker OHLC, order-book, payout, settlement or balance data.

## Candle and timing requirements

- EMA and Bollinger: 40 closed M1 candles plus the forming candle.
- Alligator: 50 closed M1 candles plus the forming candle when visible.
- The existing Quotex clock synchronization, pair/timeframe confirmation, chart-minute alignment, 2-of-3 read consensus and minute-boundary publication gate remain enabled.
- The Alligator engine uses past-only SMMA calculations; its conventional line offsets are not used to shift values into the future.

## Capture and device profile

- Target analysis cadence: about 300 ms, subject to Android/device load.
- Capture dimension cap: 1024×2048 pixels.
- ImageReader queue: three buffers; latest-image acquisition and image closing after processing.
- Three chart-only RGB_565 thumbnails capped at 420×760 form a fixed-size history ring.
- ARM64 only, suitable for the Infinix X6728 target. High sampling may still increase heat, battery use and memory pressure.

## Build

- Package: `com.quotexauto.visionalligator` (side-by-side install with the previous package)
- Version: 22.0.0 (versionCode 52)
- R8 and resource shrinking enabled; ARM64 native libraries.
- GitHub Actions builds the APK and runs unit tests.

## Limitations

Scores are technical rule-quality scores, not calibrated win probabilities. Screen scaling, zoom, chart movement, overlays, OCR, capture delay and market conditions can cause errors. A signal is not a guarantee or investment advice.
