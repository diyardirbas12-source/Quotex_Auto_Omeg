# Q-LENS — Quotex Vision 3.0.0

Android M1 visual-chart analysis prototype. Q-LENS reads the chart selected by the user through Android MediaProjection. It does not connect to Quotex OHLC, symbol, payout, settlement, or server-clock APIs.

## 3.0.0 — combined quality and validation update

### Visual candle extraction
- Reads only the chart region from the captured bitmap into reusable arrays; avoids making a second full-screen pixel copy.
- Reuses the image-analysis workspace between frames to reduce allocation churn and garbage collection pressure.
- Identifies red/green components, checks candle width/height, color purity, body run, OHLC geometry and per-candle extraction confidence.
- Separates the currently forming candle from closed candles and exposes the count and average visual extraction quality.
- Keeps the detector scoped to the current fixed chart ROI. Chart layout, color palette, zoom, indicators, overlays, and screen scaling can still affect extraction.

### Historical walk-forward test
- Uses the currently visible, screen-extracted closed candles, capped to the latest 180.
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
Version: `3.0.0` (versionCode 22)
