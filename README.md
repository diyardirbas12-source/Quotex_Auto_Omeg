# Q-LENS — Quotex Vision 2.2.0

Android M1 chart-analysis prototype. It reads visible candlestick colors and geometry from a user-shared screen. It does not receive official Quotex OHLC quotes, symbol metadata, or broker timestamps.

## Exactly one active entry strategy

The only entry path remains EMA9/EMA21 + 3-of-4:
- EMA9 above EMA21 is mandatory for UP; EMA9 below EMA21 is mandatory for DOWN.
- At least 3 of 4 votes must align: EMA direction, close versus EMA9, RSI(14) versus 50, and latest candle body.
- The active chart needs 30 valid completed candles (not 50). The currently forming candle may be used for the pre-close candidate only when the chart analyzer has detected 30 candles.

No weighted directional fallback or alternative entry engine can create UP/DOWN.

## Why 2.2.0 can produce more timely signals without removing the strict core

The 2.1.0 version required 50 candles and every secondary confirmation to pass simultaneously. That made signals unavailable on charts showing fewer than 50 completed candles and could reject an otherwise strong trend for one secondary metric alone.

Version 2.2.0:
- Restores the minimum to 30 valid candles. ADX(14) is calculated only after the required OHLC history is available.
- Keeps all mandatory trend-structure gates: EMA21 slope aligned and at least 0.35 ATR, EMA9/EMA21 gap at least 0.35 ATR, EMA alignment in 2 of the last 3 candles, ADX(14) at least 22, and +DI/-DI aligned.
- Requires at least 2 of 3 secondary confirmations: RSI in the directional band (53–75 UP / 25–47 DOWN), MACD histogram aligned, and 8-candle directional efficiency at least 0.25.
- A strong EMA + 3-of-4 candidate is still rejected if the mandatory trend gates fail or fewer than 2 of 3 secondary confirmations agree.

This reduces redundant all-or-nothing rejections while preserving a strict structural trend gate. It can increase the number of signals relative to 2.1.0, but does not guarantee a better win rate.

## Signal and score

UP/DOWN appears only after the single voting rule and every mandatory trend gate pass, plus at least 2 of 3 secondary confirmations. WAIT means that the rule is not currently valid or screen-derived candle data is incomplete/invalid. The 70–95 score is a technical-confluence meter, not a measured win rate, probability of profit, or guarantee of accuracy.

The local paper journal records only signals whose confluence score is at least 81. It does not place orders or interact with the Quotex trading account.

## Timing and display stability

The service can latch the first valid candidate from the forming candle once 30 visible candles are detected and recalculates in the final 10 seconds before the local M1 wall-clock boundary. This uses the Android phone clock, not the Quotex broker clock, so timing is approximate.

## Floating panel

The panel starts compact. Tap the chip or + to expand it, drag the Q-LENS header to move it, and tap − to collapse it.

## Important limits

Candle OHLC data is approximated from screen pixels and relative chart geometry. Chart theme, zoom, layout, overlays, candle width, and scaling can affect extraction. Without a complete matching OHLC series, RSI and MACD remain diagnostics only; Q-LENS will not issue an entry signal. A strict filter cannot repair an incorrectly recognized candle.

The paper journal is a local visual simulation. It does not log in to Quotex, access the broker's demo balance, place orders, or click Buy/Sell. Outcomes are estimated from successive detected candle coordinates, not exact broker settlement quotes or contract expiry. It does not model payout, execution delay, spread, rejected orders, or broker tie rules.

No strategy is proven profitable by these code changes. These thresholds are engineering heuristics, not proof of predictive accuracy. Validate using time-ordered market data and an untouched demo sample before considering real-money use.
