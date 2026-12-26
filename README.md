# Q-LENS — Quotex Vision 1.2.0

Android visual chart-analysis prototype with local RSI, EMA and MACD calculations, direction scoring and a paper-signal journal.

## Version 1.2.0 changes

- Progressive directional-strength score from 0 to 100. It expresses rule-based indicator alignment, not a probability of success.
- Displays numeric MACD line, Signal line and Histogram values.
- Separates immediate momentum (last five closed candles) from the general trend (EMA21 against EMA50).
- Displays received-frame and analyzed-frame counters separately.
- Converts detected candle OHLC coordinates to a normalized 0–100 chart-relative vertical scale, making values resolution-independent.
- Keeps the rightmost forming candle out of indicator calculations.
- Adds a local SQLite paper journal. Directional signals are recorded once per closed-candle signature and resolved against the next detected closed candle.
- Shows paper-journal totals, wins, losses, draws, pending signals, win rate, and recent entries.

## Build and installation

Open branch `quotex-vision-indicators` in Android Studio or use the GitHub Actions workflow **Q-Lens Android APK**. The workflow builds a debug APK, runs unit tests and uploads the APK artifact.

## Paper-journal behavior

This is a paper simulation performed inside the app. It does not log in to Quotex, access the broker's demo-account balance, send orders, or click Buy/Sell. A paper signal is resolved when a different closed-candle signature is detected. The app compares the entry and next observed closed-candle position on the normalized visual chart scale.

This method is only a rough visual outcome proxy. It does not model exact expiry time, payout, spread, execution delay, rejected orders, ties under broker rules, or the broker's official settlement. For a real Quotex demo-account test, the user must compare the app's recorded signal/time with the broker's displayed demo result manually.

## Measurement limits

The app does not receive original broker OHLC values, exact asset prices, symbol metadata, or broker timestamps. Candle prices are extracted from screen pixels and normalized to a relative chart scale of 0–100. The printed MACD values are therefore chart-relative units, not official Quotex MACD values or currency prices.

Screen layouts, chart zoom, theme, overlays, scaling, and auto-resizing can affect extraction. The strength score is a hand-designed alignment score and is not trained or calibrated against a verified historical dataset. A high score is not a win probability, and UP/DOWN does not imply a proven predictive edge.

Use the app only for observation and controlled demo testing. Do not rely on it for real-money trades.
