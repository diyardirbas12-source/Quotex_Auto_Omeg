# Minute RSI 1.1

Android M1 closed-candle analysis for Quotex OTC data using an independent third-party feed.

## Features
- Manual request for 120 candles. There is deliberately no timer-based polling.
- Rejects incomplete, stale, unclosed, malformed or time-discontinuous candle data.
- Computes Wilder RSI(14), EMA(9/21), MACD histogram and ATR(14).
- Conservative UP / DOWN / WAIT rule score. A score is indicator confluence, not a win probability.
- Shows approximate 20-candle support/resistance and the last closed candle time.
- Does not log in to Quotex, read the broker screen, store the API key, or place trades.
- Unit tests cover RSI edge cases and invalid/stale market data.

## Data source
OTCharts is independent and is not an official Quotex API. Create an OTCharts key yourself and choose the Quotex book. Never enter Quotex credentials. Access depends on your key's plan and enabled instruments. The free tier is limited and has no live streaming; use the provider's stream endpoint only when your plan permits it. Candle polling on a timer is intentionally disabled to avoid consuming request quota.

## Build
Run the GitHub Actions workflow named Minute RSI APK. The debug APK is published as the Minute-RSI-APK workflow artifact when the build and unit tests pass.
