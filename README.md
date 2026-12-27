# Q-LENS — Quotex Vision 10.0.0

Android M1 visual-chart analysis prototype. Q-LENS reads the chart selected by the user through Android MediaProjection. It does not connect to Quotex OHLC, symbol, payout, settlement, or server-clock APIs.

## 3.0.0 — combined quality and validation update

### Visual candle extraction
- Reads only the chart region from the captured bitmap into reusable arrays; avoids making a second full-screen pixel copy.
- Reuses the image-analysis workspace between frames to reduce allocation churn and garbage collection pressure.
- Identifies red/green components, checks candle width/height, color purity, body run, OHLC geometry and per-candle extraction confidence.
- Separates the currently forming candle from closed candles and exposes the count and average visual extraction quality.
- Keeps the detector scoped to the current fixed chart ROI. Chart layout, color palette, zoom, indicators, overlays, and screen scaling can still affect extraction.

### Historical walk-forward test
- Uses the currently visible, screen-extracted closed candles, capped to the latest 5,000; the actual count is limited by the chart viewport.
- Reserves the final 30% of the visible sequence as a chronological holdout, with at least 20 earlier candles as warm-up.
- For each holdout target candle, rebuilds the strategy from candles strictly before that target; no later candle is passed to the predictor.
- Reports wins, losses, draws, skipped predictions, directional accuracy, and prediction coverage separately.
- Refuses to show a meaningful accuracy value until at least four holdout candles exist.
- This is a limited visual-chart backtest, not a broker-grade independent historical dataset. It is not a substitute for exporting true, timestamped OHLC data from the platform.

### Online automatic calibration
- Stores four strategy evidence features (trend, momentum, price action, and independent setup) alongside each paper signal.
- Updates bounded, normalized model weights only when a paper signal's intended M1 interval has elapsed and a changed closed-candle signature is available.
- Ignores draws and unresolved records. It uses a conservative learning rate and regularization.
- Keeps the fixed baseline weights until at least 25 matured WIN/LOSS examples are collected.
- The model calibrates evidence weights; it does not guarantee a better win rate and does not change direction based on an unresolved future candle.

### M1 timing
- Anchors the device epoch clock to Android elapsed-realtime when capture starts and then measures minute intervals with the monotonic clock.
- A wall-clock jump during capture is detected and shown in the interface instead of shifting the active minute boundary.
- The app still has no direct Quotex server-time feed. The lock is aligned to the device clock at session start; a broker/server offset cannot be confirmed by this app.

### Stable signal publishing
- Gathers frame agreement during the final 20 seconds of the device-clock minute.
- Attempts to lock one UP/DOWN decision when 10 seconds remain, using four matching valid reads from a seven-read window with a score floor of 60.
- A conservative fallback requires at least three reads for the same majority direction; tied or insufficient data is rejected.
- The locked decision is prepared for the next M1 interval and remains fixed through that interval. If no valid decision is ready, Q-LENS shows SCAN instead of recycling an expired direction.


## 4.0.0 — immutable minute signals and performance center

### Immutable target-minute lock
- A dedicated one-shot latch accepts only UP/DOWN and commits one decision to a single target M1 interval.
- The latch rejects a second decision for the same interval, including a later opposite direction or a higher score. It can accept a new decision only for a later interval.
- The service retrieves the already-committed decision at the minute boundary. If no valid decision was locked for that target minute, the app shows SCAN rather than reusing an expired signal.
- Unit tests cover same-minute overwrite rejection, later-minute acceptance, invalid SCAN candidates, and session reset.

### Capture and clock diagnostics
- Measures the difference between Android Image.timestamp and elapsedRealtimeNanos when the frame reaches the analysis callback.
- Shows the latest latency, rolling mean over up to 60 received frames, session maximum, and sample count. A missing timestamp is not represented as a valid zero-delay measurement.
- Reports the signed offset between Android wall time and the monotonic epoch anchored at capture start. A jump greater than the configured threshold is flagged.
- This is a local-device clock consistency check. The app has no Quotex server-time feed and cannot verify broker clock offset or order-execution latency.

### Advanced performance center
- Adds a dedicated dashboard for total, pending, resolved, wins, losses, draws, error rate and decisive-signal win rate.
- Allows the user to label the currently selected Quotex asset manually. New paper signals inherit that label; older rows remain under “غير محدد”.
- Groups resolved paper outcomes by asset and by strategy name, without inventing performance for strategies that were not recorded.
- Draws a cumulative curve from the latest 40 decisive paper outcomes, adding +1 for WIN and −1 for LOSS. The curve is a count-based paper metric, not financial return.
- Keeps the raw signal history, capture-delay metrics and local clock diagnostics in the same dashboard.

### Interpretation limits
- A result is “correct” only within the app's visual paper journal, using the visible chart's relative coordinates. It is not broker-confirmed settlement data.
- Per-asset statistics are only as accurate as the asset label the user enters before generating new records.
- Strategy comparison is meaningful only when multiple strategy names actually occur in the resolved journal.


## 5.0.0 — adaptive visual engine and multi-strategy walk-forward

### Adaptive candle vision
- Expands the screen scan region and detects the broadest dense colour band as the chart area instead of relying exclusively on a fixed vertical ROI.
- Estimates two dominant saturated candle hues in the frame and classifies bullish/bearish components using an adaptive HSV palette. The standard green/red palette is retained as a fallback.
- Uses candle-width limits relative to the chart width and body-run density to estimate body bounds separately from full component bounds. Thin, detached fragments are merged into a wick only when they are close to a body's horizontal axis, geometrically plausible, and have the same colour class.
- Tracks candle IDs between frames using normalized x-position and normalized OHLC geometry, reducing identity resets when the visible chart is translated or vertically zoomed.
- Reports the detected chart band, estimated palette, number of active tracks, and matched tracks.
- Broad UI elements and isolated control/indicator colour patches are rejected by the chart-band density and candle-shape checks. This is a visual heuristic, not semantic UI recognition: a dense overlay or an indicator that closely imitates candle geometry can still be mistaken for a candle. Keep the floating overlay collapsed and outside the chart.

### Multi-family market context
- Adds independent Trend/EMA, Momentum, Breakout, and Support/Resistance votes.
- Computes short/long ATR ratio and a market-state label for trending, ranging, transitional, low-volatility, or high-volatility conditions.
- Flags upside/downside false breakouts when the candle pierces a recent channel but closes back inside with a rejection wick.
- Finds repeated local high/low pivot clusters as approximate resistance/support levels and scores proximity/touches.
- Fuses these votes with the existing multi-horizon indicator engine. The combined score remains a technical-confluence index, not a probability of success.

### Regime transitions
- Detects transitions between market-state labels during a capture session and displays the previous/current state and transition count.
- Regime annotations do not overwrite or reverse the direction already locked for the target minute.

### Imported OHLC research and walk-forward
- Adds local CSV import for timestamp, open, high, low, close; validates OHLC geometry, rejects duplicate timestamps, and sorts rows chronologically.
- Stores each imported asset's dataset separately on-device. No external market API or Quotex account data is accessed.
- Supports up to 5,000 bars for the walk-forward test. The importer accepts at most 10,000 rows but the validation engine intentionally evaluates only the latest 5,000.
- Imported OHLC tests require a 50-candle warm-up and at least 10 out-of-sample candles. Screen-derived tests retain a shorter 20-candle warm-up, but remain constrained by candles visible in the chart viewport.
- Uses expanding-window, rolling-origin evaluation. For target index *t*, prediction features and strategy decisions are built only from bars before *t*. The target candle is used only to score the prediction after it closes.
- Reports predictions, wins, losses, draws, missed predictions, directional accuracy, prediction coverage, and fold count. Imported per-asset results are stored and displayed separately.
- A dedicated unit test mutates the target/future segment and verifies that the prediction at the same target index remains unchanged.

### Important research limits
- A CSV file is only as trustworthy as its source, asset symbol, timeframe, session coverage, and timestamp convention. Timestamps without an explicit timezone are interpreted as UTC. Convert them before import when the source uses local time.
- The visual candle engine operates on chart-relative 0–100 values, not official market prices. Adaptive color estimation cannot prove that every detected shape is a real candle, nor can it guarantee full exclusion of all indicator panels or UI overlays.
- Support/resistance is a pivot-cluster estimate, not an exchange order-book level. Market-regime labels and false-breakout flags are heuristic classifications.
- The walk-forward output measures historical directional classification and coverage on the supplied data; it does not simulate broker payout, spreads, execution delay, slippage, expiry settlement, or live trading performance.
- No accuracy or profit level is guaranteed. Validate on a demo account and inspect the imported source data before using signals.

## Paper-journal result timing fix

Paper records are associated with the target minute and are not resolved on the previous candle's close. A result becomes eligible only after the target minute expires and a new closed-candle signature is observed. Entry and exit are estimated from relative on-screen chart coordinates. They are not actual Quotex execution or settlement prices.

## Interface and device performance
- The dashboard now separates live visual diagnostics, chronological holdout performance, online-calibration state, local clock status, and paper journal results.
- Detection-quality percentage is a visual extraction diagnostic, not model accuracy.
- Reusable ROI buffers reduce full-frame allocation overhead on mid-range Android hardware.
- The compact floating overlay now opens at the top edge, above the default chart ROI. Keep it collapsed during capture to avoid covering chart pixels.

## Important limits
- Candle values are chart-relative coordinates (0–100), not official market prices.
- The ROI currently assumes the chart is in the approximate upper-middle area of the captured display; layout changes may require detector adjustment.
- Red/green candle colors are supported; non-standard palettes may need calibration.
- The walk-forward sample is limited to candles visible on the current chart and may be too small to support robust conclusions.
- A hit rate calculated from visually estimated paper outcomes can be affected by chart scale, scroll, missed candles, candle spacing, and capture timing.
- The score is a technical-confluence index, not a calibrated probability of profit.
- The local clock is not the Quotex server clock. Verify timing and all results on a demo account before considering any live use.
- Q-LENS never places orders, clicks Buy/Sell, or accesses account balances.

Package: `com.quotexauto.vision`  
Version: `5.0.0` (versionCode 24)


## 9.0.0 — single multi-timeframe entry engine

- The final signal path uses one strategy only: completed M5 trend, followed by an M1 pullback and rejection trigger.
- Five consecutive timestamped M1 bars are aggregated into one M5 OHLC bar. Incomplete or non-consecutive five-minute buckets are discarded.
- The current chart must remain on M1 so the app can time the next M1 entry. M5 direction is calculated internally from the local M1 archive.
- At least 45 consecutive M1 candles and 8 complete M5 candles are required before the new engine can issue an entry candidate.
- The app seeds the local screen-derived M1 archive from visible closed candles, then refreshes it once per minute. Timestamps are estimated from Android's local monotonic session clock.
- A candidate must pass the single M5→M1 setup, a modest technical score floor of 70/100, basic visual-quality checks, and 4 matching reads out of 6.
- Signal locking occurs around 30 seconds before the next M1 candle begins. If the setup is not present at the deadline, that minute is skipped instead of issuing a late or contradictory signal.
- The score is a technical-confluence index, not a probability of success. Screen-derived OHLC remains relative chart geometry rather than official broker prices; zoom, chart scaling, missing candles, and device/server clock offsets can affect it.


## 10.0.0 — simple M4 trend / 10-second M1 signal

- Uses visible closed M1 candles directly; signal generation no longer waits for the on-device SQLite candle archive.
- Four consecutive M1 bars are aggregated into one completed M4 candle. Incomplete groups and gaps are discarded.
- One active strategy only: EMA 3/6 direction and slope on M4, with a simple M1 candle-direction confirmation.
- The minimum history is 24 visible M1 candles (six completed M4 candles).
- A candidate is stabilized with two matching readings out of three. The app opens its candidate window with 12 seconds left and attempts to lock the signal at 10 seconds before the next M1 interval.
- The floating panel shows only the direction, completed M4 candle count, pair, and a short status message.
- Keep the Quotex chart on M1. The app constructs M4 internally from visible M1 candles so it can still time the next one-minute entry.
- Screen-extracted candle values and their timestamps are estimated from the screenshot and Android's clock; they are not official Quotex OHLC or server timestamps. The score is a technical filter, not a probability or a guarantee.


## 11.0.0 — H1 trend and Quotex UTC synchronized minute entry

- The chart must be set to H1 (one-hour candles). OCR supports H1, 1H and 60 MIN.
- One active method only: EMA 3/6 alignment, EMA6 slope, last close relative to EMA6, and the direction of at least two of the latest three completed hourly candles.
- At least six completed hourly candles are required.
- The signal is locked around 10 seconds before the next M1 minute boundary. The overlay shows the target entry and one-minute expiry as HH:mm:ss UTC.
- Before a signal is accepted, the app must read the UTC clock shown on the Quotex screen in two consistent OCR samples. Synchronization expires if the clock is no longer visible.
- Entry is targeted at the start of the displayed minute, not when the advance signal appears. A one-minute expiry is displayed separately.
- This is OCR-based clock matching, not an official server API; OCR delays and display refresh can introduce small timing error.
- Screen-extracted candles remain relative visual values, not official Quotex OHLC. The displayed score is a heuristic technical filter, not a probability or a guarantee.
