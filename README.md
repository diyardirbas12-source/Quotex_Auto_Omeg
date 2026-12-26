# Q-LENS — Quotex Vision 2.1.0

Android M1 chart-analysis prototype. It reads visible candlestick colors and geometry from a user-shared screen. It does not receive official Quotex OHLC quotes, symbol metadata, or broker timestamps.

## Exactly one active entry strategy

The single entry model remains EMA9/EMA21 + 3-of-4:
- EMA9 above EMA21 is mandatory for UP; EMA9 below EMA21 is mandatory for DOWN.
- At least 3 of 4 votes must align: EMA direction, close versus EMA9, RSI(14) versus 50, and the latest candle body.

No weighted directional fallback or alternative entry engine can create UP/DOWN.

## Strict rejection filters added in 2.1.0

A candidate that passes EMA direction and 3-of-4 voting is still rejected unless every condition below is met:
- At least 50 valid candles with consistent OHLC values and strictly increasing candle positions.
- EMA21 slope aligned with the candidate and at least 0.35 ATR over the recent five-candle interval.
- EMA9/EMA21 separation of at least 0.35 ATR.
- EMA direction retained in at least 2 of the latest 3 candles.
- ADX(14) at least 22, with +DI/-DI aligned to the candidate direction.
- RSI within a conservative band: 53–75 for UP and 25–47 for DOWN. This excludes neutral and very extended readings.
- Eight-candle directional efficiency of at least 0.25 to reject choppy movement.
- MACD histogram aligned with the candidate direction.

These are filters on the same strategy, not alternative ways to produce a signal. They intentionally reduce the number of entries. WAIT is expected in weak, sideways, inconsistent, overextended, or noisy conditions.

## Signal and score

UP/DOWN appears only after the single voting rule and every strict filter pass. WAIT means that at least one required condition failed, or the screen-derived candle data is incomplete or invalid. The 70–95 score is a technical-confluence meter, not a measured win rate, probability of profit, or guarantee of accuracy. A score of 80 does not mean 80% of future trades will win.

The local paper journal records only signals whose confluence score is at least 81. It does not place orders or interact with the Quotex trading account.

## Timing and display stability

The service holds a decision stable between scheduled updates and recalculates in the final 10 seconds before the local M1 wall-clock boundary. This uses the Android phone clock, not the Quotex broker clock, so timing is approximate.

## Floating panel

The panel starts compact. Tap the chip or + to expand it, drag the Q-LENS header to move it, and tap − to collapse it.

## Important limits

Candle OHLC data is approximated from screen pixels and relative chart geometry. Chart theme, zoom, layout, overlays, candle width, and scaling can affect extraction. Without a complete matching OHLC series, RSI and MACD remain available as diagnostics but Q-LENS will not issue an entry signal. A strict filter cannot repair an incorrectly recognized candle. Select the pair inside Quotex; Q-LENS analyzes the visible chart and cannot change the pair itself.

The paper journal is a local visual simulation. It does not log in to Quotex, access the broker's demo balance, place orders, or click Buy/Sell. Outcomes are estimated from successive detected candle coordinates, not exact broker settlement quotes or contract expiry. It does not model payout, execution delay, spread, rejected orders, or broker tie rules.

No strategy is proven profitable by these code changes. These stricter filters are engineering heuristics, not proof of higher out-of-sample predictive accuracy. Validate using time-ordered historical data and an untouched demo sample before considering real-money use.
