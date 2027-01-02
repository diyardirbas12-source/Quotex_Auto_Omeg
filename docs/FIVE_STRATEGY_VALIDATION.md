# Validation gates for the five independent strategy engines

## Required automated checks

- Assemble the Android debug APK.
- Run JVM unit tests for the five-strategy catalogue, insufficient history, invalid OHLC, flat-market no-trade behavior, standalone support/resistance rejection, false-breakout close-back-inside confirmation, and the MTF history gate.
- Run Android lint.

## Strategy inventory

The app contains only these five engines:
1. Trend Following + Pullback.
2. Support & Resistance Rejection.
3. False Breakout / Liquidity Sweep.
4. Bollinger Bands Squeeze.
5. Multi-Timeframe Analysis.

Entry patterns are isolated inside their owning engine. No Alligator, old EMA-only, Bollinger reversal, or Donchian strategy remains in the app source, tests, manifest, or build workflow.

## Multi-timeframe data constraint

M1 candles are read from the chart's visible pixels. M5 and M15 are aggregated from the same latest complete 15-minute-aligned M1 window. At least 75 completed M1 candles are required. These are derived timeframes, not independent broker OHLC feeds.

## What a successful build proves

Build, tests and lint prove compile-time integration and the covered synthetic rule cases only. They do not prove profitability, execution accuracy, real-time signal quality, or any win rate. Manual demo testing must still verify screen capture, chart crop, candle extraction, overlay behavior, and the M1/M5/M15 aggregation assumptions on the target device.
