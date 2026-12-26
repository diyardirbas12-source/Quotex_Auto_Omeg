# Q-LENS — Quotex Vision 1.9.0

Android M1 chart-analysis prototype that reads visible candle colors and geometry from a user-shared screen. It does not use official Quotex OHLC quotes, symbol metadata, or broker timestamps.

## One active strategy: EMA9/EMA21 + 3-of-4 confirmation

The entry rule preserves the stricter v1.7 setup:
- EMA9/EMA21 direction is mandatory.
- At least 3 of 4 conditions must point in the same direction: EMA direction, close relative to EMA9, RSI(14) relative to 50, and the latest candle body direction.

EMA50, EMA21 slope, MACD histogram, and the last three candles' momentum add confirmation strength. They do not veto a valid EMA-led 3-of-4 setup.

## UP/DOWN instead of a permanent WAIT

When at least 30 valid candles are available, Q-LENS always reports the EMA-led direction. If the strict 3-of-4 rule is not complete, it shows the weaker directional bias with a score below 80 instead of leaving WAIT on screen. WAIT is reserved for fewer than 30 candles or incomplete/invalid candle data. If EMA9 and EMA21 are tied, EMA21 slope, then EMA50, then recent price movement are used only as tie-breakers; those fallback directions are not high-quality entry setups.

## Score meaning

A score of 81–95 is reserved for the original EMA-required 3-of-4 rule plus a meaningful EMA9/21 spread and slope and at least two secondary confirmation factors from EMA50, EMA21 slope, MACD histogram, and recent three-candle momentum. A score of 50–79 is a directional bias only; it is not an entry-quality signal. A sideways or weak EMA structure cannot receive 80+ merely because three simple checks happen to align. The score is a rule-based confluence meter, not a measured win rate, probability of profit, or evidence of predictive accuracy. It cannot truthfully be guaranteed above 80 on every signal.

## Stability and timing

The first valid UP/DOWN direction is displayed as soon as enough candles are detected and remains latched instead of changing on every screen frame. One new decision is published during the final 10 seconds before the local M1 wall-clock boundary. This timing uses the Android phone clock, not the broker's timestamp or candle countdown, and is therefore approximate.

## Floating panel

The panel starts compact to avoid covering Quotex controls. Tap the chip or + to expand it, drag the Q-LENS header to move it, and tap − to collapse it.

## Important limits

Candle OHLC data is approximated from screen pixels and relative chart geometry. Chart theme, zoom, layout, overlays, candle width, and scaling can affect extraction. Select the pair inside Quotex; Q-LENS analyzes the visible chart and cannot switch the pair itself.

The paper journal is a local visual simulation. It does not log in to Quotex, access the broker's demo balance, place orders, or click Buy/Sell. Outcomes are estimated from successive detected candle coordinates, not exact broker settlement quotes or contract expiry. It does not model payout, execution delay, spread, rejected orders, or broker tie rules.

No strategy is proven profitable by this software. Validate the signal engine on a demo account with a large, untouched out-of-sample sample before considering real-money use.
