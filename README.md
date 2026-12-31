# Q-ENGINE PRO 25.0.0 — 100 Independent Quotex Visual Strategies

Android application for local, screen-based analysis of the visible Quotex M1 chart. This branch adds fifty new standalone rule engines to the fifty-engine research pack and connects the complete 100-engine catalogue to the live market-regime router.

## Installation identity

- Application ID: `com.quotexauto.qenginepro100`
- Version: `25.0.0` (versionCode `73`)
- Namespace: `com.quotexauto.omega`
- Minimum Android SDK: 26
- Target / compile SDK: 35 (Android 15)
- ABI: ARM64
- Local processing; no paid prediction API or external prediction server is required.
- The package ID is different from Q-ENGINE PRO 24.0.0, so both versions can be installed side by side.

## Live decision path

`ScreenAnalyzerService` uses `MinuteStrategySelectionLatch` and `IndependentMarketStrategyRouter`. The router classifies the closed M1 history, chooses the corresponding strategy family, identifies one eligible standalone engine and holds that selection stable for the current minute.

The catalogue contains exactly 100 unique IDs and names: 20 trend engines, 20 range/reversion engines, 20 breakout engines, 20 reversal engines and 20 momentum engines. The original 50 are retained; the additional 50 have separate rule IDs and rule branches.

- One selected engine provides one direction. No majority vote, averaging, or requirement that all strategies agree.
- Each engine has its own closed-candle setup rule. A common validity and forming-candle quality check is applied inside the standalone engine, not by adding another strategy's vote.
- The separate legacy Bollinger, Moving Average, Alligator and Price Action modules remain as fallback paths where supported.
- If no strategy in the applicable family qualifies, the service returns WAIT instead of forcing an unrelated engine.
- The internal `SCAN` placeholder is presented to users as `WAIT` when valid history exists but no setup qualifies, and as `NO DATA` when the screen feed/history is missing or stale.
- The catalogue UI allows each strategy to be enabled or disabled independently.

The complete index and rule IDs are documented in [docs/STRATEGY_CATALOG_100.md](docs/STRATEGY_CATALOG_100.md).

## Market and candle data

- The live M1 router requires 40 completed M1 candles; individual engines can require more.
- Up to 80 recent candles are available to the 100-engine rule calculations.
- The forming candle is a trigger only; the regime classifier uses completed M1 history.
- M4 context is synthesized locally from consecutive groups of four completed M1 candles. It is not authoritative broker M4 OHLC.
- The vision engine reconstructs chart-relative OHLC geometry from pixels. These values are not exchange/broker prices.
- Invalid OHLC, non-monotonic candle positions, stale frames and low visual confidence result in WAIT.
- The visible Quotex clock is used for synchronization and minute-boundary alignment. There is no private broker clock or direct market-data feed.

## Timing

The existing gate is intentionally retained: the candidate window opens before the next M1 boundary and finalization is attempted in the 5.0-to-4.5-second interval before that boundary. The signal is then fixed for the target minute.

An exact 0.000-second publication from screen capture cannot be guaranteed: Android frame delivery, chart rendering and clock recognition are asynchronous. Waiting for the first post-boundary frame would also make the displayed signal late. The 5-second pre-boundary lock is therefore the current operating mode; it is not represented as a verified zero-latency event. Actual capture and overlay latency must be measured on the target phone.

## Independent selection and performance evidence

- `StrategyEnablementStore` stores a distinct on/off setting for each of the 100 IDs.
- The paper journal now records strategy name, pair and detected market regime, and tracks all 100 names.
- `StrategyPerformanceRanking` uses the Wilson 95% lower confidence bound rather than raw win-rate sorting.
- A ranking is used only when every currently qualified candidate has at least 25 resolved win/loss outcomes for the same pair and regime. If this condition is not met, the service uses deterministic catalogue order among the setups that qualify and explicitly labels the ranking as unproven.
- User-facing neutral states are `WAIT` when valid data exists but no strategy setup qualifies, and `NO DATA` when capture/history is missing or stale.
- The screen-derived paper journal is not a verified broker execution log. It must not be described as a historical backtest or a calibrated probability.

## Backtesting

- `IndependentStrategyBacktestingEngine` evaluates each of the 100 rule engines separately using chronological OHLC input. The app exposes this through a CSV/M1 import panel; enter the symbol and actual net payout ratio before running.
- For each target candle, the predictor receives only the closed history strictly before the target. The target candle is used only to score the prediction.
- It groups trades by strategy and detected market regime and delegates chronological training/calibration/out-of-sample metrics to `OutOfSampleBacktestingEngine`.
- At least 50 signals are required for an individual engine to produce a three-way 60/20/20 walk-forward report, leaving at least 10 outcomes in the final out-of-sample partition.
- This is a **closed-candle setup proxy**, not an exact reproduction of the live signal: ordinary M1 OHLC files do not contain the screenshot of the still-forming candle taken five seconds before its close. Exact parity needs timestamped intraminute snapshots.
- The imported payout ratio must reflect the actual observed payout. At payout ratio (r), the break-even win rate before other costs is (1/(1+r)). For an 80% net payout this is about 55.6%; a 50% win rate is not profitable under that payout.

## Tests and verification

- Registry invariants: 100 entries, 100 unique IDs, 100 unique names and 20 engines per family.
- Runtime test: each engine is evaluated against rising, falling and choppy synthetic candle histories; this checks execution safety, not profitability.
- Wilson confidence-bound tests.
- Existing regime, candle-close, signal-latch, capture and out-of-sample tests remain in the project.
- GitHub Actions builds the debug APK and runs JVM unit tests on each branch push.

A passing build or unit test does not prove a strategy profitable. No verified historical Quotex OHLC corpus or independently measured live outcome sample is bundled in this repository.

## Android 14/15 capture requirements

Screen capture uses Android MediaProjection, a user-approved capture session and a media-projection foreground service. Each capture session requires fresh user consent; a MediaProjection token must not be reused to create multiple virtual displays. Android 15 also restricts launching a media-projection foreground service from BOOT_COMPLETED.

## Limitations

- No Quotex API, broker account access, balance reading or automatic order placement.
- Screen-derived candle values can be wrong if zoom, theme, chart layout, overlays or display scaling change.
- An M4 context assembled from M1 bars is an internal approximation.
- OTC prices, payout changes, chart rendering and timing latency can materially change results.
- Test on a demo account and retain every result, including losses, before drawing performance conclusions.
