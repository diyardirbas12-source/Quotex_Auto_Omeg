# Five Independent Strategies — Quotex Android

Standalone Android companion for visual analysis of the visible Quotex M1 chart.

## Only five strategy engines

1. **Trend Following + Pullback** — EMA20 pullback, EMA50 pullback, structural breakout/retest, pause-and-continuation.
2. **Support & Resistance Rejection** — swing-level rejection, equal-level rejection, role-reversal retest, range-edge rejection.
3. **False Breakout / Liquidity Sweep** — swing failure, equal-high/low sweep, two-candle confirmation, failed breakout close.
4. **Bollinger Bands Squeeze** — squeeze breakout, breakout retest, bandwidth expansion with momentum.
5. **Multi-Timeframe Analysis** — M1 entry trigger confirmed by derived M5 and M15 trend alignment; requires at least 75 completed M1 candles.

No Alligator, legacy EMA-only engine, Bollinger reversal engine, Donchian engine, or previous strategy catalogue is included. Each named strategy has its own detector and independently callable entry-pattern functions. The router selects one completed setup in fixed priority order: liquidity sweep, Bollinger squeeze, support/resistance rejection, multi-timeframe, then trend pullback. It never votes, averages, merges or silently substitutes an engine. If no engine has a valid setup, the result is WAIT.

## Signal rules and limits

- Only closed candles are evaluated; the rightmost forming candle is excluded.
- OHLC is estimated locally from screen pixels and candle colors. It is not broker-native data and may be inaccurate.
- M5 and M15 are aggregated from consecutive visible M1 candles. They are not independent broker feeds; gaps or missing candles can reduce their validity.
- A quality score is a rule-based setup score, not a probability of winning.
- The 62/68/75 score levels are admission thresholds, not verified accuracy rates.
- Synthetic unit tests validate detector behavior and compilation. They do not prove profitability, execution quality or live-market win rate.
- No strategy guarantees profit or eliminates losses. Validate every engine on demo data and out-of-sample samples before risking funds.

## Build checks

GitHub Actions runs:
- `:app:assembleDebug`
- `:app:testDebugUnitTest`
- `:app:lintDebug`

Application ID remains `com.quotexauto.fivestrat` so this build updates the existing independent app package.
