# Seven Independent Strategies — Quotex Android

Standalone Android companion for visual analysis of the visible Quotex M1 chart.

## Only seven strategy engines

1. **Trend Following + Pullback** — EMA20 pullback, EMA50 pullback, structural breakout/retest, pause-and-continuation.
2. **Support & Resistance Rejection** — swing-level rejection, equal-level rejection, role-reversal retest, range-edge rejection.
3. **False Breakout / Liquidity Sweep** — swing failure, equal-high/low sweep, two-candle confirmation, failed breakout close.
4. **Bollinger Bands Squeeze** — squeeze breakout, breakout retest, bandwidth expansion with momentum.
5. **Multi-Timeframe Analysis** — M1 entry trigger confirmed by derived M5 and M15 trend alignment; requires at least 75 completed M1 candles.
6. **Range Mean Reversion** — lower-edge rejection, upper-edge rejection, failed range break, and reversion toward the range mean.
7. **Momentum Breakout** — range-expansion breakout, breakout retest, three-candle impulse, and pause continuation.

## Routing: classify first, then run one engine

The router calculates the market regime first. It then invokes exactly one entry engine for that regime:
- Squeeze release → Bollinger Bands Squeeze.
- Strong range breakout → Momentum Breakout.
- Low-efficiency sideways range (including failed range-edge breaks) → Range Mean Reversion.
- Liquidity sweep outside a stable sideways regime → False Breakout / Liquidity Sweep.
- Confirmed level rejection outside a range → Support & Resistance Rejection.
- Aligned M1/M5/M15 context → Multi-Timeframe Analysis.
- Directional trend without the higher-timeframe route → Trend Following + Pullback.

There is no cross-engine voting, averaging, signal merging, or fallback. If the selected engine has no completed setup or does not meet the score threshold, the result remains WAIT. A different engine is not tried on the same candle.

Each named strategy has its own detector and independently callable entry-pattern functions. No Alligator, legacy EMA-only engine, Bollinger reversal engine, Donchian engine, or previous strategy catalogue is included.

## Signal rules and limits

- Only closed candles are evaluated; the rightmost forming candle is excluded. General engines start from 30 closed candles; Bollinger Squeeze needs 42, Range Mean Reversion 40, Trend Following 55, and Multi-Timeframe 75.
- A CALL/PUT decision is locked to the latest closed-bar fingerprint so repeated screen frames do not change its direction. A new closed candle permits a new analysis.
- OHLC is estimated locally from screen pixels and candle colors. It is not broker-native data and may be inaccurate.
- M5 and M15 are aggregated from consecutive visible M1 candles. They are not independent broker feeds; gaps or missing candles can reduce their validity.
- A quality score is a rule-based setup score, not a probability of winning.
- The 62/68/75 score levels are admission thresholds, not verified accuracy rates.
- Unit tests use synthetic candles to validate isolated detectors and regime routing. They do not prove profitability, execution quality or live-market win rate.
- No strategy guarantees profit or eliminates losses. Validate every engine on demo data and out-of-sample samples before risking funds.

## Build checks

GitHub Actions runs:
- \`:app:assembleDebug\`
- \`:app:testDebugUnitTest\`
- \`:app:lintDebug\`

Application ID remains \`com.quotexauto.fivestrat\` so this build updates the existing independent app package.
