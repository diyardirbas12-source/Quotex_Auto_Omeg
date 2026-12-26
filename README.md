# Q-LENS — Quotex Vision 2.5.0

Android M1 visual chart-analysis prototype. It reads visible candlestick colors and geometry from a user-shared screen. It does not receive official Quotex OHLC quotes, symbol metadata, or broker timestamps.

## 2.5.0 adaptive signal engine

- With at least 20 valid closed candles, the engine selects the strongest UP or DOWN candidate using weighted evidence from EMA 9/21/50, DMI/ADX, RSI, MACD histogram, short-term momentum, candle body/close location, and recent swing structure.
- Sideways compression, opposing indicators, extreme RSI, and overextension reduce the displayed confluence score and add explicit warnings. These conditions no longer suppress every otherwise valid directional candidate.
- A valid candidate is displayed continuously. The finalized one-minute signal is recorded near the end of the minute, with 2-of-3 analyzed-frame agreement. If frame capture is intermittent, the last valid candidate may be finalized with a score deduction and a visible fallback note.
- The previous minute's finalized direction expires at the next minute boundary.

## Signal availability and score

WAIT remains only when the chart cannot be read safely: fewer than 20 valid closed candles, malformed/inconsistent candle geometry, or missing OHLC components required for DMI/ATR. Removing WAIT under those conditions would mean inventing a direction from unusable data.

The displayed score is a technical-confluence index, not a win probability, measured forecast accuracy, or guarantee of profit. More frequent UP/DOWN output does not imply better predictive accuracy; weak and choppy conditions are deliberately labeled with lower strength and warnings.

## Screen-data limitations

Candle OHLC data is approximated from screen pixels and relative chart geometry. Chart theme, zoom, layout, overlays, candle width, and scaling can affect extraction. This app does not fetch official Quotex market data or read the broker's server clock. A strategy filter cannot repair incorrectly detected candles or compensate for missing data.

The local paper journal is a visual simulation. It does not log in to Quotex, access a broker balance, place orders, or click Buy/Sell. Outcomes are estimated from successive detected candle coordinates, not exact broker settlement quotes or contract expiry. It does not model payout, execution delay, spread, rejected orders, or broker tie rules.

Use the signals on a demo account first. No strategy is proven profitable by these changes.
