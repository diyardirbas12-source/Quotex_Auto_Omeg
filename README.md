# Q-LENS — Quotex Vision 2.6.0

Android M1 visual chart-analysis prototype. It reads visible candlestick colors and geometry from a user-shared screen. It does not receive official Quotex OHLC quotes, symbol metadata, or broker timestamps.

## 2.6.0 multi-factor confirmation

- The engine produces UP or DOWN as soon as two valid closed candles can be read. The first reading is explicitly provisional; it does not pretend that RSI(14), EMA50, or ADX are fully warmed up.
- The direction is composed from three separately weighted groups: multi-horizon trend (EMA9/21/50, slope, DMI and price position), momentum (ROC, MACD histogram, RSI level/change), and price action (candle body, close location, recent body sequence and swing structure).
- Price features are normalized by estimated ATR. This makes the weighting less sensitive to chart scale than fixed raw-price thresholds.
- RSI extremes, extension from EMA9, compression, and disagreement between evidence groups lower the confluence score and add warnings; they do not erase a valid directional reading.
- During the final seconds of a minute, the app uses short rolling 2-of-3 frame confirmation and finalizes at most one journal entry per minute. A missing-data case is never converted into a fabricated signal.
- A finalized direction expires at the next minute boundary.

## Signal availability and score

The interface does not use WAIT as a signal. It displays SCAN only when fewer than two closed candles are available or the detected OHLC geometry is missing, invalid, or internally inconsistent. With two valid closed candles the app shows a preliminary UP or DOWN direction, while marking the short sample and incomplete indicator warm-up.

The displayed score is an indicator-confluence index, not a win probability, measured forecast accuracy, or guarantee of profit. More frequent UP/DOWN output does not imply better predictive accuracy. The app has not been validated against a sufficiently large, timestamp-aligned Quotex OHLC dataset.

## Screen-data limitations

Candle OHLC data is approximated from screen pixels and relative chart geometry. Chart theme, zoom, layout, overlays, candle width, and scaling can affect extraction. This app does not fetch official Quotex market data or read the broker's server clock. A strategy filter cannot repair incorrectly detected candles or compensate for missing data.

The local paper journal is a visual simulation. It does not log in to Quotex, access a broker balance, place orders, or click Buy/Sell. Outcomes are estimated from successive detected candle coordinates, not exact broker settlement quotes or contract expiry. It does not model payout, execution delay, spread, rejected orders, or broker tie rules.

Use the signals on a demo account first. No strategy is proven profitable by these changes.
