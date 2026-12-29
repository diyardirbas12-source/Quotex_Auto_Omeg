# Q-LENS 20.0.0 — BB + Moving Average

Q-LENS is an Android visual chart analyzer for the currently visible Quotex chart. It reads candles from an Android MediaProjection capture and displays analysis in a movable floating window. It does not place trades and does not read official broker OHLC, order-book, payout, balance, or settlement data.

## One active strategy family

The live decision path contains **one strategy family only: Bollinger Bands + Moving Average**.

- **Bollinger Bands (20, 2σ):** middle band, upper band, lower band and band width.
- **Moving averages:** EMA20 and EMA40 define directional bias and slope.
- **Trend mode:** waits for EMA20/EMA40 alignment, a pullback toward EMA20, and a directional M1 continuation candle. It rejects overextended triggers and entries too close to the opposing Bollinger boundary.
- **Range mode:** waits for a rejection at an outer Bollinger boundary, a close back inside the band, and a follow-through candle that still has room toward the middle band.
- **Transition / high-volatility conditions:** no forced direction. A missing setup remains SCAN.

The two modes are not separate strategy votes. The engine classifies the current state and selects the applicable mode. RSI, MACD, Alligator, Donchian, CHoCH and the former strategy matrix do not participate in live entry decisions.

## Automatic local calibration

The app records paper outcomes only after the exact target M1 candle has been observed and validated from the screen. Outcomes are stored locally for the active pair and BB/MA mode.

- Keeps a rolling sample of up to 30 resolved wins/losses per mode and pair.
- Does not adapt until at least 20 decisive outcomes are available.
- Adjusts only bounded entry strictness values (minimum score, trigger-body threshold, pullback tolerance and maximum extension).
- Does not rewrite application code, train a general-purpose AI model, or use unresolved/stale screenshots as labels.
- Older strategy journal rows are cleared during the version-8 journal migration so they cannot contaminate the new BB/MA calibration.

This is conservative outcome-based calibration, not proof of predictive accuracy. The visible chart can rescale or be misread, so every result remains a paper estimate.

## Screen capture and floating analysis

1. Open Quotex and select the asset and **M1** timeframe.
2. Open Q-LENS and grant Android's screen-capture permission.
3. Grant overlay permission so the floating analysis window can remain above Quotex.
4. Start live analysis. Keep the chart visible and avoid placing the overlay over candle bodies or the visible clock.
5. The app confirms the displayed pair, timeframe and UTC clock before it can publish a signal.
6. The floating window can be collapsed, expanded and moved. Stop analysis from the app when finished.

To reduce memory usage, capture is capped at 900×1800 pixels, the image buffer holds two frames, and the analyzer processes at most about 1.5 frames per second. On a device whose display is already below the cap, the original screen dimensions are retained.

## Signal timing and safeguards

- Requires 40 completed M1 candles plus a separately detected forming candle.
- Requires stable candle geometry, regular candle spacing, pair/timeframe confirmation and a synchronized visible UTC clock.
- Uses 2 matching directions out of 3 recent reads before locking a signal.
- Keeps the existing minute-boundary publication gate and movable floating window.
- UP / DOWN are technical directions, not a probability or a guarantee. A SCAN state means no qualified setup is currently present.

## APK size and build

- Android package: com.quotexauto.vision
- Version: 20.0.0 (versionCode 49)
- Debug and release builds enable R8 code shrinking and resource shrinking.
- The unused advanced-statistics screen, extended Material icon dependency and Compose debug tooling dependency were removed. The packaged native OCR libraries are restricted to ARM64 to exclude x86 and 32-bit copies.
- GitHub Actions builds the debug APK and runs unit tests after each push.

## Important limitations

The candle OHLC is inferred from screen pixels. Zoom changes, chart scrolling, screen overlays, missing bars, OCR errors and autoscaling can affect the measurements. The app has no official Quotex market-data or settlement integration, and does not execute trades. Test only in a demo environment and do not treat paper results as a verified live win rate.
