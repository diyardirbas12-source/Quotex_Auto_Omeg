# Q-LENS — Quotex Vision 1.8.0

Android screen-based M1 chart-analysis prototype. It reads visible candle colors and geometry from a user-shared screen. It does not receive official Quotex OHLC data, symbol metadata, or broker timestamps.

## One active model: weighted EMA + RSI + MACD momentum

The app uses one weighted directional model, not several independent strategies. Its score combines:
- EMA 9 versus EMA 21 structure.
- EMA 21 slope across recent candles.
- Current close relative to EMA 9.
- RSI(14) distance from 50.
- MACD histogram direction and magnitude.
- Three-candle price momentum.
- Latest candle body direction and size.

When at least 30 valid candles are available, Q-LENS selects the stronger relative direction and displays UP or DOWN. It does not stay in WAIT merely because one indicator disagrees. WAIT is reserved for missing, invalid, or insufficient screen-derived candle data.

The 50–95 score is a weighted indicator-agreement meter, not a probability of profit, win rate, or measured accuracy. Low scores mean the directional evidence is weak; they must not be interpreted as a strong entry.

## Signal stability and timing

Q-LENS shows the first valid directional reading as soon as enough candles have been recognized. It keeps that direction stable instead of recalculating the visible signal on every captured frame.

One new entry candidate is finalized in the final 10,000 milliseconds before each local one-minute wall-clock boundary. The candidate uses the currently forming candle and remains latched until the next publication window. The paper journal records only the scheduled publication, not every preview frame.

The timing gate uses the Android phone clock, not a broker timestamp or the Quotex countdown. Phone clock drift, capture delays, a chart interval other than M1, or a broker clock offset can move the actual publication time. It cannot guarantee an exact 10-second lead relative to the broker.

## Floating panel

The live panel starts compact so it does not cover Quotex controls. Tap the chip or + to expand it. Drag the Q-LENS header to move it. Tap − to collapse it.

## Important limits

Candle OHLC values are approximated from screen pixels and relative chart geometry. Chart theme, zoom, layout, overlays, candle width, and screen scaling can affect extraction. The app cannot change the selected Quotex pair: select the pair in Quotex, and Q-LENS analyzes the visible chart.

The paper journal is an internal visual simulation. It does not log in to Quotex, access the broker's demo balance, place orders, or click Buy/Sell. Outcomes are estimated from successive detected candle coordinates, not exact broker settlement or expiry quotes. The journal does not model payout, execution delay, spread, rejected orders, or broker-specific tie rules.

No strategy is proven profitable by this software. The scoring change is a code-level model improvement, not evidence of higher out-of-sample accuracy. Validate it on a demo account and collect a sufficiently large, untouched sample before considering any real-money use.
