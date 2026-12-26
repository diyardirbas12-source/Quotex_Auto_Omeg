# Q-LENS — Quotex Vision 2.7.0

Android M1 visual chart-analysis prototype. It reads visible candlestick colors and geometry from a user-shared screen. It does not receive official Quotex OHLC quotes, symbol metadata, or broker timestamps.

## 2.7.0 five-second multi-horizon confirmation

- The engine continues to show UP or DOWN whenever at least two internally consistent candles are readable. SCAN is reserved for missing, unreadable, or inconsistent chart data; forcing a direction from unusable pixels would fabricate a signal.
- The directional estimate combines three groups: multi-horizon trend (EMA 9/21/34/50 when warmed up, slope, DMI and price position), momentum (ROC 3/6/12, MACD histogram, RSI level/change), and price action (candle body, close location, recent body sequence and swing structure).
- Price features are normalized by estimated ATR. Short histories are explicitly penalized: under 20 candles, under 34 candles, and before EMA50 is available, the confluence score is reduced and the reason names the missing confirmation.
- The app starts collecting frame agreement during the final 10 seconds of the device-clock minute. It uses the currently forming candle during this pre-close window, requires 2-of-3 matching screen analyses where available, and locks the final direction when about 5 seconds remain before the next device-clock minute.
- Consensus strength is averaged across agreeing frames rather than copied from the single highest-scoring frame. If the screen stream is intermittent, the last valid directional estimate can still be displayed with a penalty and a fallback note.
- A finalized direction expires at the next minute boundary.

## Signal availability and score

The interface does not use WAIT as a valid market direction. It displays SCAN only when there are fewer than two usable candles or the detected OHLC geometry is missing, invalid, or internally inconsistent. With valid candles, it always presents the strongest UP or DOWN directional estimate; early estimates are marked as weak/provisional through the score and warnings.

The displayed score is an indicator-confluence index, not a win probability, measured forecast accuracy, or guarantee of profit. More frequent UP/DOWN output does not imply better predictive accuracy. The strategy has not been validated against a sufficiently large, timestamp-aligned Quotex OHLC dataset.

## Screen-data and timing limitations

Candle OHLC data is approximated from screen pixels and relative chart geometry. Chart theme, zoom, layout, overlays, candle width, and scaling can affect extraction. This app does not fetch official Quotex market data or read the broker's server clock. The five-second lock is based on the Android device clock, so it may not match the Quotex candle boundary exactly. A strategy filter cannot repair incorrectly detected candles or compensate for missing data.

The local paper journal is a visual simulation. It does not log in to Quotex, access a broker balance, place orders, or click Buy/Sell. Outcomes are estimated from successive detected candle coordinates, not exact broker settlement quotes or contract expiry. It does not model payout, execution delay, spread, rejected orders, or broker tie rules.

Use the signals on a demo account first. No strategy is proven profitable by these changes.
