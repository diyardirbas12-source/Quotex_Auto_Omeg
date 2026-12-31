# Q-ENGINE PRO 24.0.0 — Four-Core Quotex Visual Analyzer

Android application for local, screen-based analysis of visible Quotex M1 candles. This release adds a separate execution path that routes one of four independent core engines by the classified market regime.

## Installation identity

- Application ID: `com.quotexauto.qenginepro`
- Version: `24.0.0` (versionCode `72`)
- Namespace: `com.quotexauto.omega`
- Minimum Android SDK: 26
- Target / compile SDK: 35
- Target device profile: ARM64, including Infinix HOT 60i
- Local processing; no paid API or external prediction server is required.

The new application ID is different from the earlier Q-LENS/Omega package IDs and is intended to allow side-by-side installation.

## Active decision path

`ScreenAnalyzerService` now calls `IntelligentStrategyCoordinator`. The previous 50-engine extension pack remains in the repository for reference and separate testing, but it is not pooled into this release's core live decision path.

The coordinator classifies completed M1 candles and activates one engine only:

| Market regime | Active engine |
|---|---|
| Strong Uptrend / Strong Downtrend | Alligator when its own closed-candle setup is present; otherwise Moving Average |
| Weak Trend | Alligator when its own setup is present; otherwise Moving Average |
| Sideways Market / Low Volatility | Bollinger Bands |
| Breakout / Reversal | Price Action |
| High Volatility / Market Transition | No entry engine; diagnostic WAIT |

Engines do not vote, average directions, or require unanimous agreement. Other engines are not used to manufacture confirmation. A selected engine must produce its own valid setup.

### Core modules

- `MarketRegimeEngine`: nine actionable market classifications plus insufficient-data handling.
- `MarketRegimeHysteresis`: requires two matching visual reads before committing a new regime/direction.
- `IntelligentStrategyCoordinator`: single-engine routing, stable strategy identity and explicit WAIT reasons.
- `SignalScoringEngine`: bounded 0–100 evidence score using rule quality, M1/M4 alignment, momentum, candle sequence, strategy fit, visual quality, stability and conflict risk.
- `CorePriceActionStrategy`: independent breakouts, failed breakouts and range-edge rejection.
- `OutOfSampleBacktestingEngine`: chronological 60/20/20 training/calibration/test split and per-strategy/per-regime metrics.
- `MinuteSignalLatch`: existing immutable target-minute signal lock.
- `ChartVisionAnalyzer`, `CandleFrameTracker`, `CandleGeometryValidator`: visible candle extraction, temporal tracking and OHLC validation.

## Data and timeframe handling

- Minimum history for the core regime engine: 40 completed M1 candles.
- The forming candle is a trigger only; it is not admitted into the closed-candle regime history.
- M4 context is synthesized from consecutive groups of four completed M1 candles. It is not authoritative broker M4 OHLC.
- The vision engine reconstructs chart-relative OHLC geometry from pixels. These values are not exchange/broker prices.
- Invalid OHLC, non-monotonic candle positions, stale frames and low visual confidence result in WAIT rather than a forced direction.
- The visible Quotex clock is used for synchronization and minute-boundary alignment. The app does not have access to a private broker clock or direct market-data feed.

## Timing and signal integrity

The existing capture, visible-clock synchronization, chart-minute alignment and target-minute lock remain in the service. A locked target-minute signal is not reversed or rewritten. If timing or visual-data checks fail, the candidate is cancelled/omitted rather than converted to the opposite direction.

The coordinator opens a candidate window 11 seconds before the next M1 boundary and attempts finalization only in the 5.0-to-4.5-second interval. If the lock window is missed, that minute is skipped instead of publishing a late signal. Actual timing must still be verified on the target device because screenshot latency and OCR timing vary.

## WAIT diagnostics

The coordinator emits explicit reason identifiers, including:

- `INSUFFICIENT_CANDLES`
- `LOW_IMAGE_QUALITY`
- `CONFLICTING_DIRECTION`
- `MARKET_TRANSITION`
- `WEAK_MOMENTUM`
- `STRATEGY_NOT_APPLICABLE`
- `STALE_SCREEN_DATA`
- `SYNCHRONIZATION_ERROR`
- `INVALID_CANDLE_DATA`
- `SIGNAL_SCORE_TOO_LOW`

The score is an evidence-quality score. It is not a calibrated probability of winning.

## Testing and evidence limits

Unit tests cover regime classification, hysteresis, four-engine selection boundaries, price-action no-signal behavior, score bounds and chronological out-of-sample splitting. GitHub Actions builds the APK and runs local JVM unit tests.

The backtesting module calculates win rate, signal frequency, maximum losing streak, maximum drawdown in stake units, expected value per stake, and grouped performance by strategy and regime. No claim of profitability or any particular win rate is made: the repository does not include a verified historical Quotex OHLC dataset or an independently measured live outcome sample for this release. The out-of-sample engine must be fed chronologically verified outcomes before its metrics can be interpreted.

## Important limitations

- Integration is by Android MediaProjection screen capture, not a Quotex API.
- No order placement, account access, balance reading or payout verification is performed.
- Visual candle reconstruction can fail when chart zoom, theme, layout, overlays or display scaling change.
- Screen capture, clock OCR, entry latency, payout and OTC market behavior can materially affect outcomes.
- A successful build or passing unit test does not establish trading profitability. Test on a demo account and record every signal, including losses, before drawing performance conclusions.
