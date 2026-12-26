# Q-LENS — Quotex Vision 1.3.0

Android screen-based chart-analysis prototype with exactly two enabled signal strategies.

## Selected strategies

1. **Trend Pullback (EMA 9/21/50):** requires aligned EMA structure, a recent pullback toward EMA9, a confirmed close back through EMA9, RSI in a directional momentum band, and a supporting/strengthening MACD histogram.
2. **Bollinger Range Reversal:** runs only in a compressed/flat regime. The prior close must pierce the 2-standard-deviation Bollinger band, the latest close must return inside it, RSI must turn back from an extreme zone, and the candle must show directional rejection.

No other strategy generates UP/DOWN. RSI, EMA and MACD values outside those two definitions are displayed as diagnostics only. If neither setup is complete, the app returns WAIT. It does not relax conditions simply to force more signals.

## Strategy-specific paper journal

Each generated paper signal is tagged with its strategy name. Resolved paper outcomes are grouped and displayed separately for the two strategies. The SQLite schema migrates existing local journal data and labels older entries as "غير محددة".

The paper journal is an internal visual simulation. It does not log in to Quotex, access the broker's demo balance, place orders, or click Buy/Sell. Outcomes are estimated from successive closed-candle coordinates on the captured chart, not exact broker settlement or expiry quotes. The journal does not model payout, execution delay, spread, rejected orders, or broker-specific tie rules.

## Measurement limits

The app does not receive original broker OHLC values, exact asset prices, symbol metadata, or broker timestamps. Candle values are extracted from screen pixels and normalized to a relative chart scale of 0–100. The printed MACD values are therefore chart-relative units, not official Quotex MACD values or currency prices.

Chart theme, zoom, layout, overlays and screen scaling can affect extraction. The strength score is a hand-designed rule score, not a statistically calibrated probability or verified win probability. A signal is not proof of predictive edge.

## Build and installation

Open branch `quotex-vision-indicators` in Android Studio or run the GitHub Actions workflow **Q-Lens Android APK**. CI builds the debug APK, runs unit tests and uploads the APK artifact.

Use controlled demo testing only. Do not rely on screen-derived signals for real-money trades.
