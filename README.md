# Q-LENS — Quotex Vision 2.3.0

Android M1 chart-analysis prototype. It reads visible candlestick colors and geometry from a user-shared screen. It does not receive official Quotex OHLC quotes, symbol metadata, or broker timestamps.

## 2.3.0 strategy changes

The entry engine remains directionally constrained by EMA9/EMA21 and at least 3 of 4 aligned votes:
- EMA direction.
- Close relative to EMA9.
- RSI(14) relative to 50.
- Direction of the latest candle body.

The trend filters now use volatility-normalized adaptive boundaries: ADX(14) >= 17, EMA21 slope >= 0.10 ATR, EMA9/EMA21 separation >= 0.12 ATR, stable EMA alignment in at least 2 of the last 3 candles, and a directional +DI/-DI spread of at least 3. The engine also checks recent higher-high/higher-low or lower-high/lower-low structure, directional momentum, price extension from EMA9, and at least 2 of 3 independent confirmations (RSI band, MACD histogram, directional efficiency).

A strong impulse may satisfy the structure check only when ADX, efficiency, and DI spread are all substantially stronger. A candidate must still reach a minimum technical-confluence score of 78/100. Lowering a single threshold cannot bypass the other gates.

## Multi-frame stability

A candidate must agree in at least 3 of the last 5 analyzed screen frames before it can be latched as UP or DOWN. This filters short-lived one-frame chart-recognition changes. At each minute publication window, an unconfirmed direction is cleared rather than carrying an old signal into a new minute.

## Score and validation

The displayed score is a technical-confluence index. It is not a win probability, measured forecast accuracy, or guarantee of profit. A score of 78/100 does not mean 78% successful trades.

The code changes are engineering adjustments, not proof of improved predictive accuracy. A valid accuracy claim requires timestamp-aligned Quotex M1 OHLC data, realistic payout/expiry handling, time-ordered backtesting, and a separate untouched out-of-sample or demo-forward test. The on-screen pixel-derived candle series is not sufficient to establish such a claim.

## Screen-data limitations

Candle OHLC data is approximated from screen pixels and relative chart geometry. Chart theme, zoom, layout, overlays, candle width, and scaling can affect extraction. This app does not fetch official Quotex market data or read the broker's server clock. A strategy filter cannot repair incorrectly detected candles or compensate for missing data.

The local paper journal is a visual simulation. It does not log in to Quotex, access a broker balance, place orders, or click Buy/Sell. Outcomes are estimated from successive detected candle coordinates, not exact broker settlement quotes or contract expiry. It does not model payout, execution delay, spread, rejected orders, or broker tie rules.

Use the signals on a demo account first. No strategy is proven profitable by these changes.
