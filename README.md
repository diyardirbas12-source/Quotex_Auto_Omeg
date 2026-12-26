# Q-LENS — Quotex Vision 2.0.0

Android M1 chart-analysis app prototype. It reads visible candlestick colors and geometry from a user-shared screen. It does not receive official Quotex OHLC quotes, symbol metadata, or broker timestamps.

## Exactly one active strategy: v1.7 EMA9/EMA21 + 3-of-4

All alternative strategy/fallback engines have been removed from the active signal path. Every UP/DOWN entry comes from this one rule:
- EMA9 above EMA21 is mandatory for UP; EMA9 below EMA21 is mandatory for DOWN.
- At least 3 of 4 votes must align: EMA direction, close relative to EMA9, RSI(14) relative to 50, and latest candle body direction.

## Precision filters added to the same strategy

The original EMA + 3-of-4 rule remains mandatory. To reduce weak crossover and sideways-market entries, the same signal must also pass:
- EMA21 slope aligned with the signal direction.
- EMA9/EMA21 separation of at least 0.55 times the recent mean absolute close movement.
- EMA9/EMA21 direction retained in at least 2 of the latest 3 detected candles.

EMA50, MACD histogram, MACD histogram change, and last-three-candle momentum improve the strength score. They do not create an alternate signal. The extra precision filters can reduce the number of entries and may leave WAIT more often in choppy markets; that is intentional rather than fabricating a direction.

## Signal and score

UP/DOWN appears only after the single strategy's entry rule and its EMA-strength filters are satisfied. WAIT means that the rule is not currently valid or the screen-derived candle data is incomplete/invalid. The 70–95 score is a weighted technical-confluence meter, not a measured accuracy rate, win probability, or guarantee of profit. A score of 80+ does not mean that 80% of future trades will win.

The local paper journal records only signals whose confluence score is at least 81. It does not place orders or interact with the Quotex trading account.

## Timing and display stability

The first valid signal is shown when the live chart analysis has enough candles. The decision is held stable between scheduled updates and is recalculated in the final 10 seconds before the local M1 wall-clock boundary. This uses the Android phone clock, not the Quotex broker clock, so the timing is approximate.

## Floating panel

The panel starts compact. Tap the chip or + to expand it, drag the Q-LENS header to move it, and tap − to collapse it.

## Important limits

Candle OHLC data is approximated from screen pixels and relative chart geometry. Chart theme, zoom, layout, overlays, candle width, and scaling can affect extraction. Select the pair inside Quotex; Q-LENS analyzes the visible chart and cannot change the pair itself.

The paper journal is a local visual simulation. It does not log in to Quotex, access the broker's demo balance, place orders, or click Buy/Sell. Outcomes are estimated from successive detected candle coordinates, not exact broker settlement quotes or contract expiry. It does not model payout, execution delay, spread, rejected orders, or broker tie rules.

No strategy is proven profitable by these code changes. The increase in rule filters is a technical design change, not proof of higher out-of-sample predictive accuracy. Validate using a demo account and a sufficiently large, untouched sample before considering real-money use.
