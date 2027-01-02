# Fifteen Independent Strategies — Quotex Android

Standalone Android companion for visual analysis of the visible Quotex M1 chart.

## Fifteen independent strategy engines

The original seven engines remain, with eight additional engines. Each engine has a separate pattern family and evaluates entries only after the market-regime router selects that engine.

1. **Trend Following + Pullback** — EMA20 pullback, EMA50 pullback, structural breakout/retest, pause-and-continuation.
2. **Support & Resistance Rejection** — swing-level rejection, equal-level rejection, role-reversal retest, range-edge rejection.
3. **False Breakout / Liquidity Sweep** — swing failure, equal-high/low sweep, two-candle confirmation, failed breakout close.
4. **Bollinger Bands Squeeze** — squeeze breakout, breakout retest, bandwidth expansion with momentum.
5. **Multi-Timeframe Analysis** — M1 entry trigger confirmed by derived M5 and M15 trend alignment; requires at least 75 completed M1 candles.
6. **Range Mean Reversion** — lower-edge rejection, upper-edge rejection, failed range break, reversion toward the range mean.
7. **Momentum Breakout** — range-expansion breakout, breakout retest, three-candle impulse, pause continuation.
8. **RSI Divergence Reversal** — regular bullish/bearish divergence and hidden bullish/bearish divergence, each requiring a closed-candle price confirmation.
9. **Stochastic Oscillator Reversal** — oversold/overbought %K-%D cross and recovery/roll-down breakout patterns.
10. **MACD Momentum Shift** — signal-line cross, zero-line cross, histogram turn, histogram continuation after a pullback.
11. **Ichimoku Cloud Structure** — bullish/bearish Kumo breakout, Kumo retest, Tenkan/Kijun cross, Kijun reclaim.
12. **Parabolic SAR Trend Flip** — bullish/bearish SAR reversal and bullish/bearish SAR retest.
13. **Donchian Channel Breakout** — upper/lower channel close and upper/lower channel retest.
14. **Keltner Channel Breakout** — upper/lower ATR channel expansion and upper/lower channel retest.
15. **Heikin-Ashi Trend Transition** — bullish/bearish color flip, doji break, and three-bar alignment.

## Routing: classify first, then run one engine

The router uses a deterministic priority order to assign each closed-candle snapshot to exactly one market regime:

1. Bollinger squeeze release.
2. Strong range-expansion momentum breakout.
3. Moderate Donchian channel breakout/retest.
4. Keltner ATR-channel expansion/retest.
5. Stable sideways range (Range Mean Reversion owns its edge failures).
6. Liquidity sweep outside a stable range.
7. RSI divergence reversal.
8. Stochastic overbought/oversold transition.
9. MACD momentum phase shift.
10. Parabolic SAR trend flip/retest.
11. Ichimoku cloud transition.
12. Heikin-Ashi candle-state transition.
13. Support/resistance rejection.
14. M1/M5/M15 derived alignment.
15. Trend pullback.

This is deterministic routing, not a vote: after a regime is selected, only its matching entry engine is evaluated. If that engine does not confirm an entry or the setup score is below the selected mode threshold, the result remains WAIT. The router does not fall through to a second engine on the same candle. This prevents signal merging and direction conflicts; it does not guarantee that the classifier will always identify a regime.

## Signal rules and limits

- Only closed candles are evaluated; the rightmost forming candle is excluded. The general minimum is 30 closed candles; individual engines require their own history, including 40 for RSI divergence, 53 for Ichimoku, 55 for Trend Following, and 75 for Multi-Timeframe.
- A CALL/PUT decision is locked to the latest closed-bar fingerprint so repeated screen frames do not change its direction. A new closed candle permits a new analysis.
- OHLC is estimated locally from screen pixels and candle colors. It is not broker-native data and may be inaccurate.
- M5 and M15 are aggregated from consecutive visible M1 candles. They are not independent broker feeds; gaps or missing candles can reduce their validity.
- A quality score is a rule-based setup score, not a probability of winning.
- The 62/68/75 score levels are admission thresholds, not verified accuracy rates.
- Unit tests use synthetic candles to validate isolated detectors and regime routing. They do not prove profitability, execution quality or live-market win rate.
- No strategy guarantees profit or eliminates losses. Validate every engine on demo data and out-of-sample samples before risking funds.

## Build checks

GitHub Actions runs:
- `:app:assembleDebug`
- `:app:testDebugUnitTest`
- `:app:lintDebug`

Application ID remains `com.quotexauto.fivestrat` so this build updates the existing independent app package.
