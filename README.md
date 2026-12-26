# Q-LENS — Quotex Vision 1.4.0

Android screen-based chart-analysis prototype with **one** enabled entry strategy.

## The only active strategy: EMA Trend-Pullback M1

The app generates UP or DOWN only when all of the following conditions are met:

1. **Trend structure:** EMA 9, EMA 21 and EMA 50 are aligned in the same direction, and EMA 21 is sloping with the trend.
2. **Pullback:** one of the last five closed candles approaches EMA 9 without structurally breaking EMA 50.
3. **Closed-candle confirmation:** the latest closed candle is directional, has a meaningful body, closes beyond the preceding candle's high/low, and is not excessively extended from EMA 9.
4. **Momentum:** RSI(14) is in a directional momentum zone and moving with the signal; MACD histogram is on the same side of zero and strengthening.
5. **Trend strength:** Wilder ADX(14) is at least 18 and DI+/DI- confirms the same direction.

If any required condition is absent, the result is WAIT. The app deliberately does not force an entry. It evaluates closed candles only and excludes the forming candle from the indicator inputs.

## Paper journal

The local SQLite journal records signals from the active EMA Trend-Pullback strategy only. Existing records from earlier versions are preserved in the database but are not mixed into the active strategy's results. The dashboard shows the signal count, pending/resolved outcomes, wins, losses, draws and an indicative win rate for the active strategy.

This is an internal visual simulation. It does not log in to Quotex, access the broker's demo balance, place orders, or click Buy/Sell. Outcomes are estimated from successive closed-candle coordinates on the captured chart, not exact broker settlement or expiry quotes. The journal does not model payout, execution delay, spread, rejected orders, or broker-specific tie rules.

## Measurement limits

The app does not receive original broker OHLC values, exact asset prices, symbol metadata, or broker timestamps. Candle values are reconstructed from screen pixels and normalized to chart-relative coordinates. RSI, EMA, MACD, ATR and ADX are therefore calculated on estimated visual values, not the broker's official price feed.

Chart theme, zoom, layout, overlays and screen scaling can affect extraction. The strength score is a hand-designed confluence score, not a statistically calibrated probability or verified win probability. A UP/DOWN signal is not proof of predictive edge.

There is no universally best strategy for every market, asset or session. The selected rules are a single, testable trend-following setup, not a claim of guaranteed or established profitability. Research on intraday technical rules reports mixed findings and repeatedly highlights sensitivity to market, costs and out-of-sample testing.

## Build and installation

Open branch `quotex-vision-indicators` in Android Studio or run the GitHub Actions workflow **Q-Lens Android APK**. CI builds the debug APK, runs unit tests and uploads the APK artifact.

Use controlled demo testing only. Do not rely on screen-derived signals for real-money trades.
