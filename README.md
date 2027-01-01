# Q-ENGINE PRO MAX 1.0.0

Android M1 visual-analysis application for Quotex. This is a new installable application identity, separate from the previous Q-ATLAS package.

## Package and device

- Application ID: `com.quotexauto.qenginepromax`
- Version: `1.0.0` (versionCode `1`)
- Namespace: `com.quotexauto.omega`
- Minimum Android SDK: 26
- Target / compile SDK: 35
- Target ABI: ARM64
- Local screen processing; no paid prediction API or prediction server.
- The distinct application ID allows it to be installed alongside the preceding Q-ATLAS build.

## Independent strategy catalogue

The catalogue contains **105 distinct engines**:
- 100 separate rule-based M1 engines across trend, range, breakout, reversal and momentum families.
- 5 standalone specialist engines: Alligator, MACD Histogram, Supertrend, Bollinger Bands only, and EMA/Moving Average only.

AUTO classifies completed M1 history, identifies qualifying engines for the current market family and ranks candidates. It selects one engine only; it does not average signals, ask all engines to agree, or take the first match as the final decision. Manual mode remains available for testing a single engine.

The global history gate is 40 completed M1 candles. An individual engine may require more data for its own indicator warm-up. If no valid setup qualifies, the output remains WAIT rather than forcing a trade.

## Market reading and screen processing

- Detects rising/falling trend, range, breakout, reversal, momentum and high-volatility regimes.
- Uses Android MediaProjection after explicit user consent.
- Reconstructs chart-relative candle geometry from the visible chart; it is not a broker OHLC feed.
- Uses chart-region detection and masking to avoid UI regions. The floating window's own screen rectangle is excluded from subsequent chart analysis.
- Bad geometry, stale frames, invalid candles and clock misalignment remain safety rejections.
- Current live analysis is for M1.

## Entry timing and signal lock

- The engine uses completed candle history to shortlist setups and the still-forming candle as the final trigger.
- A CALL/PUT direction is locked to one target M1 interval and cannot be replaced within that interval.
- Duplicate signals for the same target interval are rejected.
- The current operating publication window is 5.0–4.5 seconds before the next minute boundary.
- The display uses CALL, PUT, WAIT and NO DATA. It does not claim zero-latency execution; Android capture and chart rendering are asynchronous.

## Professional setup-quality gate

The final admission path now evaluates the selected engine with a separate, non-voting professional-style filter. It scores EMA structure, confirmed swing structure (BOS/CHoCH), liquidity sweeps, visible demand/supply or FVG context, candle body/close quality, room to the next opposing liquidity level, volatility relative to its baseline, and distance from EMA21.

The filter rejects clear risk conditions such as a directly opposing failed breakout, insufficient room to an opposing swing/liquidity level, abnormal volatility, an oversized trigger candle, a strong opposing live candle, or a late entry extended too far from the mean. Otherwise, a setup must reach 56/100 technical quality points. This score is not a win probability. The filter neither merges strategies nor reverses the selected engine's direction, and is rechecked at the target candle boundary.

Important data limit: the app has visual OHLC estimates only. It cannot truthfully calculate real order-flow, bid/ask delta, exchange volume profile, economic-news risk, or broker-native multi-timeframe candles from the current screen feed. Those are not fabricated or treated as confirmed evidence.

## Performance evidence and safeguards

- Paper outcomes are resolved against the exact target candle observed on screen; they are not broker-execution records.
- Strategy performance is separated by pair and market regime. AUTO uses a rolling window of up to the latest 100 decisive outcomes per strategy/regime.
- The 60% figure is a **research target**, not a promised or currently measured success rate. Wilson 95% lower confidence evidence is required before the UI says the 60% target is statistically supported.
- When the user saves the net payout ratio actually observed for a pair, AUTO can pause a candidate only after at least 50 recent decisive outcomes and when its Wilson 95% upper bound is below that pair's break-even win rate. Manual selection remains available for fresh testing; as the rolling evidence changes, AUTO can consider the engine again.
- The paper journal shows wins, losses, draws, the maximum consecutive losing streak, and expected value per unit staked using the saved net payout ratio. Without a saved payout ratio, expected value is shown as unavailable rather than guessed.
- A technical setup score from 0 to 100 is not a win probability.

## Score-conditioned calibration and performance drift

AUTO also reads the latest resolved paper outcomes separately for each verified pair, independent strategy and canonical market regime. When at least 40 outcomes exist overall and at least 10 are close to the current setup-strength score, a conservative beta-smoothed historical win-rate estimate is calculated for that score neighbourhood. The estimate is disclosed as historical evidence, not as a guaranteed or broker-calibrated probability.

A separate drift monitor compares up to 40 earlier resolved outcomes with the latest 20 non-overlapping outcomes. It raises an alert only after a material decline and non-overlapping Wilson 95% confidence bounds; the alert applies a modest AUTO ranking penalty and does not reverse or blend a signal. A short losing streak alone is not classified as structural drift.

## Walk-forward test

Import chronological CSV data with `time, open, high, low, close`. Each prediction uses only candles strictly before the target candle. The app separates training, calibration and out-of-sample segments and reports the limitations of a closed-candle proxy.

Ordinary M1 OHLC files do not contain the live screenshot snapshot taken shortly before the next minute. Thus, the CSV lab is not an exact reproduction of the live forming-candle trigger. For exact parity, timestamped intraminute snapshots are needed. Do not select a strategy based on in-sample performance alone.

## Important limits

- No Quotex API, broker account access, balance reading or automatic order placement.
- Chart prices and candle geometry are screen-derived and may be distorted by chart zoom, theme, overlays, scaling or payout/OTC changes.
- Synthesized higher-timeframe context is an internal approximation, not an authoritative broker feed.
- No verified dataset of historical Quotex screenshots/outcomes is bundled. No 60% profitability claim is made.
- Build/unit tests verify software behavior, not trading profitability.
- Test on a Quotex demo account first and compare the paper journal with actual demo outcomes before considering any live use.


## AUTO ADAPTIVE signal policy

AUTO ADAPTIVE continues to select and evaluate one independent strategy at a time. Its entry threshold is calibrated using only resolved paper outcomes for the same strategy, asset pair, and market regime. It waits for at least 20 decisive outcomes before adapting, uses a conservative Bayesian prior and Wilson confidence bounds, lowers the threshold by at most 5 points after sustained strong evidence, and raises it by up to 10 points when performance is weak. Four or more consecutive losses add a temporary threshold penalty. Missing, stale, tied, or unresolved outcomes are not treated as wins or losses. These controls affect signal admission only; they do not guarantee a win rate or profitability.


## Per-candle directional forecast

When at least 40 valid closed M1 candles, a valid forming candle, a synchronized Quotex clock, and a verified M1 chart are available, Q-ENGINE computes a separate UP/DOWN forecast for the next M1 candle. The forecast layer uses EMA trend, short-horizon momentum, price-path efficiency, the forming candle's body/close location, and regime-weighted mean reversion. It is not one of the ten entry strategies and does not change their independent entry conditions.

The overlay labels this separately as `PRED CALL` or `PRED PUT`; `ENTRY WAIT` still means no strategy-qualified trade. A forecast is frozen for its target minute during the finalization window and is later scored against that pair's observed closed-candle direction. The app keeps the latest 100 resolved forecasts per pair. Its 0–100 forecast-strength value is a technical score, not a probability of success. Invalid, stale, misaligned, or insufficient screen data suppresses forecasting rather than fabricating a direction.


## AUTO ADAPTIVE 100: isolated strategy ownership and diversity

AUTO routes to all 100 standalone engines by their independent family: trend, range, breakout, reversal, or momentum. Only engines belonging to the classified market family are evaluated. Each engine keeps its own rule and pair/regime performance record; no directional votes or averaged signals are used.

When a setup is selected, one strategy remains responsible for that asset pair while the market regime remains stable. A new owner is permitted only after a different tradeable regime is confirmed across two consecutive M1 intervals, or when the user explicitly disables the current engine. During a pending regime change, entry signals are suppressed rather than silently switching between similar engines.

Before selection, the AUTO shortlist is deduplicated using historical directional signal fingerprints. A pair is treated as behaviorally redundant only when the rules repeatedly emit the same direction on overlapping historical candles with sufficient sample coverage. This is a behavioral filter, not proof that the underlying rule definitions are mathematically identical.

The existing pair-and-regime performance ranking is retained. The 60% figure is a validation target only: it is described as supported only when the sample count and conservative Wilson lower confidence bound meet the configured criterion. No target win rate is guaranteed.
