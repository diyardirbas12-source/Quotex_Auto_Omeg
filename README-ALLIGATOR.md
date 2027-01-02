# Alligator Quotex

Independent Android companion for Quotex chart analysis using the Williams Alligator indicator only.

## Scope
- One decision engine: Williams Alligator (SMMA 13/8/5; chart offsets 8/5/3 are never treated as future data).
- Default is active-balanced mode (64), with balanced (69) and selective (76) alternatives. Structural gates remain active in every mode.
- Four entry patterns within the same Alligator method: awakening, pullback to teeth, re-entry and continuation.
- MediaProjection screen capture, configurable chart region, lightweight candle color/geometry estimation and floating CALL/PUT/WAIT panel.
- Closed-candle decisions, one published setup per bar, and a one-bar same-direction spacing rule.
- Package ID is com.quotexauto.alligator so it installs alongside the prior Q-ENGINE app.

## Important limits
This app estimates relative OHLC from screenshot pixels. It does not read Quotex's internal prices, broker tick data, volume, order flow or liquidity. Chart colors, zoom, timeframe and visible area affect extraction quality. A score is a setup-quality score, not a calibrated win probability. No trade outcome is guaranteed.

## Build
GitHub Actions runs the assembleDebug, testDebugUnitTest, and lintDebug Gradle tasks and uploads the debug APK on success.
