# Validation gates for the seven independent strategy engines

## Required automated checks

- Assemble the Android debug APK.
- Verify strategy-specific history gates: general 30, Bollinger Squeeze 42, Range Mean Reversion 40, Trend 55, MTF 75.
- Run JVM unit tests for the seven-strategy catalogue, insufficient history, invalid OHLC, flat-market no-trade behavior, standalone pattern detectors for each new engine, regime-first routing, no-fallback behavior, support/resistance rejection, false-breakout confirmation, and the MTF history gate.
- Run Android lint.

## Strategy inventory

The app contains only these seven engines:
1. Trend Following + Pullback.
2. Support & Resistance Rejection.
3. False Breakout / Liquidity Sweep.
4. Bollinger Bands Squeeze.
5. Multi-Timeframe Analysis.
6. Range Mean Reversion.
7. Momentum Breakout.

The new Range Mean Reversion and Momentum Breakout engines are independently callable and have four entry patterns each. The regime classifier runs before entry detection, selects one engine, and does not permit fallback to another engine after WAIT or a failed score threshold. No Alligator, old EMA-only, Bollinger reversal, or Donchian engine remains in the app source, tests, manifest, or build workflow.

## Multi-timeframe data constraint

M1 candles are read from the chart's visible pixels. M5 and M15 are aggregated from the same latest complete 15-minute-aligned M1 window. At least 75 completed M1 candles are required. These are derived timeframes, not independent broker OHLC feeds.

## Signal lock

The service evaluates closed bars only and caches the decision by the recent closed-bar fingerprint. Repeated screen frames for the same fingerprint reuse the cached decision. A new closed-bar fingerprint is required before a different decision can be published.

## What a successful build proves

Build, tests and lint prove compile-time integration and the covered synthetic rule cases only. They do not prove profitability, execution accuracy, real-time signal quality, or any win rate. Manual demo testing must still verify screen capture, chart crop, candle extraction, overlay behavior, and the M1/M5/M15 aggregation assumptions on the target device.
