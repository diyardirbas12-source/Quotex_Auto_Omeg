# Q-LENS 18.1.0 — Regime-Adaptive M1 Analysis

Android visual-chart analyzer for the currently selected Quotex chart. It reads visible candle OHLC through Android MediaProjection and chart-image processing. It does not place orders and does not claim access to official broker OHLC or settlement data.

## Twenty additional M1 strategies

The new matrix contains 20 additional price-only strategies. It does not run every strategy as an unconditional vote. It first classifies the current market regime, then evaluates only the strategies suited to that regime.

### Trend regime
1. EMA Ribbon Pullback (EMA 9/21/34).
2. MACD Zero-Line Continuation.
3. DMI/ADX Directional Drive.
4. ATR SuperTrend Continuation.
5. ROC Acceleration Continuation.

### Compression / transition regime
6. Donchian 20 Breakout.
7. Bollinger Squeeze Breakout.
8. Keltner Channel Expansion.
9. ATR Expansion Breakout.
10. NR7 Range Expansion.

### Range regime
11. Bollinger Band Re-entry.
12. RSI-2 Mean Reversion.
13. Williams %R Reversal.
14. CCI ±100 Re-entry.
15. Stochastic 14-3 Reversal.
16. Rolling Pivot Rejection.
17. Swing Pin-Bar Rejection.
18. Three-Candle Star Reversal.
19. Double Top/Bottom Neckline.
20. Liquidity Sweep Reversal.

The previous Adaptive M1 engine, multi-horizon analytics, Alligator strategy and six specialist setups remain in the project. Trend-only engines such as Alligator, Parabolic SAR and Ichimoku are counted only in trend conditions. Breakout, range and reversal tools are selected only in regimes matching their assumptions. No volume-dependent strategy is represented as volume-confirmed because the visible chart feed does not supply reliable volume data.

## Conflict arbitration

- M4 remains the higher-timeframe direction/context filter. At least 50 closed M1 candles are required, and M4 bars are aligned to the synchronized Quotex UTC minute.
- Similar indicators are normalized into shared evidence families: MACD/ROC, oscillator reversals, breakout/volatility-expansion variants, and swing/level patterns cannot multiply-count the same market evidence.
- Composite engines (Adaptive M1 and Multi-Horizon/Market Structure) remain visible for diagnostics and ranking, but cannot be counted as independent confirmation of their own component indicators.
- A single opposing strategy family cannot veto a setup. A conflict blocks entry only when at least two genuinely distinct, regime-applicable families strongly support the opposite direction and their mean score is at least 85/100.
- The router checks that M1 regime classification agrees with independent market-context classification. A strong trend-versus-range disagreement blocks the setup until the regime stabilizes.
- Failed breakouts are interpreted directionally: a failed upside break is bearish evidence, while a failed downside break is bullish evidence. They block only when they oppose M4, rather than acting as an unconditional veto.
- One opposing independent family applies a limited score penalty. Strategies from irrelevant market regimes are not counted as conflicts; unusually high volatility is screened out.
- A final technical-confluence threshold of 82/100 is retained. The score is not a win probability.

## Timing, data and limitations

- The synchronized visible Quotex UTC clock is used for minute-boundary alignment and the existing signal timing gate.
- The app reads the visible screen using Android MediaProjection. Candle OHLC is inferred from pixels and may be affected by zoom, scaling, overlays, missed candles and chart layout changes.
- The app does not connect to an official Quotex market-data, order, payout, balance or settlement API.
- Paper outcomes inferred from chart values are not verified broker settlement records.
- Strategy scores require forward testing on the same asset and chart configuration. No indicator or combination can guarantee the next one-minute candle.

## Build

Version: `18.1.0` (versionCode 39)  
Package: `com.quotexauto.vision`

GitHub Actions builds the debug APK and runs unit tests for every push to this branch.

Validate the app on a demo account before considering any real-money use.
