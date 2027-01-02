# Fifteen Independent Strategies + Overlap Guard — Quotex Android

Standalone Android companion for visual analysis of the visible Quotex M1 chart.

## Screenshot candle segmentation and calibration

The live reader detects two-dimensional candle-body components after removing thin wick/noise pixels, then samples each wick in a narrow centre window. It also rejoins same-colour body fragments when the visible horizontal price line cuts through a candle, but only when their X-centres and vertical gap identify the same candle. The Android bitmap is cropped before analysis to reduce unrelated interface pixels.

The default crop is tuned to the supplied Quotex landscape layout: left 12%, top 28%, right 60%, bottom 89% of the captured screen. This keeps the candle plot and excludes more of the trading panel, axes and lower time labels. All four edges are adjustable in the app. These are starting coordinates for this layout, not universal screen coordinates; re-calibrate after changing orientation, zoom, chart layout, or device scale.

The diagnostics distinguish discovered candles from completed candles (the latest detected candle is excluded from signal evaluation). WAIT explanations are shown in the floating overlay and the main status panel. Segmentation unit tests include adjacent same-colour bodies so that a merged run cannot silently count several candles as one.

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

## Overlap control and ownership

The live classifier assigns every closed-candle snapshot to one deterministic market regime, then invokes exactly one entry engine. Regimes share three collision domains: REVERSAL (liquidity sweep, level rejection, range mean reversion, RSI and Stochastic), BREAKOUT (Bollinger, momentum, Donchian and Keltner), and TREND (Trend Following, MTF, MACD, Ichimoku, SAR and Heikin-Ashi). Within each domain, the stated classifier priority gives the snapshot to one owner. Donchian's direct breakout threshold is capped below the strong-impulse threshold owned by Momentum Breakout; Keltner receives only channel events not already claimed by Donchian.

The live **StrategyOverlapGuard** sees only the selected engine's decision. It checks route identity, then compares it with the last accepted signal in the same collision domain and nearby ATR-normalized price area. It suppresses same-direction repeats for 75 seconds and rapid opposite-direction flips for 35 seconds. This is a conservative same-opportunity deduplicator, not a signal predictor. The memory is stored locally so restarting screen capture does not immediately repeat the same setup.

The app also runs a throttled historical overlap audit on at most the last 120 completed visible candles, no more than once every 10 minutes. Its compact UI summary reports the number of replayed bars, independent-engine historical signals, bars with multiple engine triggers, directional conflicts, and the highest pairwise Jaccard co-occurrence. This diagnostic is not fed back into the live signal decision and must not be interpreted as a winning-probability estimate.

The historical **StrategyOverlapAudit** is separate and is not called in the live loop. It can replay engines independently over past closed bars, reporting pairwise Jaccard signal co-occurrence and same/opposite-direction collisions. Co-occurrence is only a proxy for similar entry timing; it is not a return correlation, win-rate estimate, or proof that two strategies are economically identical. Audit out-of-sample data before deciding whether any pair should be merged or retired.

## Quotex clock synchronization and UTC entry timing

The app locally OCR-reads the visible Quotex `HH:mm:ss` clock and the chart's `MM:SS` M1 countdown. It requires both values to agree on the candle phase (within two seconds) and to advance consistently across two consecutive screen captures. It never falls back to the Android wall clock for entry timing.

The strategy router does not start and no CALL/PUT decision is published until the visible Quotex clock and M1 countdown agree over consecutive screen captures and the user confirms that the Quotex profile time zone is UTC. The display shows the synchronized platform UTC timestamp only; it does not recommend a time to enter a trade.

Quotex exposes a profile-level time-zone setting. Before enabling the in-app UTC confirmation, set `Profile > Time zone > UTC` inside Quotex. The companion app cannot read or change that profile setting itself, so UTC status depends on the operator's confirmation. The OCR reads pixels only; it is not a private broker API or a server-authenticated clock feed. If the screen layout moves the clock or countdown outside the reader's small capture regions, synchronization remains blocked until the layout is restored.

The OCR model is bundled and runs on-device, so screen text is processed offline; the bundled model increases the APK size. No screenshot is uploaded to a remote OCR service. The floating signal panel can be dragged with one finger and its position is saved locally. The app does not click or execute trades.

## Signal rules and limits

- Only closed candles are evaluated; the rightmost forming candle is excluded.
- Strategy analysis starts only after consecutive Quotex screen-clock/countdown readings agree and UTC has been confirmed in the Quotex profile. If synchronization fails, the router stays WAIT. The app displays platform UTC but does not recommend an entry time. The general minimum is 30 closed candles; individual engines require their own history, including 40 for RSI divergence, 53 for Ichimoku, 55 for Trend Following, and 75 for Multi-Timeframe.
- A CALL/PUT decision is locked to the latest closed-bar fingerprint so repeated screen frames do not change its direction. A new closed candle permits a new analysis.
- OHLC is estimated locally from row-segmented candle bodies and narrow wick samples. The default landscape crop is tuned to the supplied screen; accuracy can still be affected by chart zoom, theme, display scaling, overlays, candle width and image compression.
- M5 and M15 are aggregated from consecutive visible M1 candles. They are not independent broker feeds; gaps or missing candles can reduce their validity.
- A quality score is a rule-based setup score, not a probability of winning.
- The 62/68/75 score levels are admission thresholds, not verified accuracy rates.
- Unit tests include adjacent-candle segmentation, horizontal price-line body continuity, clock/countdown parsing and synchronization, UTC analysis gating, isolated-engine routing, same-zone duplicate suppression, rapid direction conflict suppression, route-identity checks, and historical overlap metrics on synthetic candles. They do not prove profitability, execution quality or live-market win rate.
- No strategy guarantees profit or eliminates losses. Validate every engine on demo data and out-of-sample samples before risking funds.

## Build checks

GitHub Actions runs:
- `:app:assembleDebug`
- `:app:testDebugUnitTest`
- `:app:lintDebug`

Application ID remains `com.quotexauto.fivestrat` so this build updates the existing independent app package.
