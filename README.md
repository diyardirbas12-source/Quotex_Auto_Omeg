# Q-LENS 16.0.0 — Alligator Trend Continuation

Android visual-chart analyzer for the currently selected Quotex chart. It reads the screen through Android MediaProjection, extracts candle OHLC visually, and never places orders.

## One entry strategy only

The only active entry strategy is **Alligator Trend Continuation**:
- Bill Williams Alligator SMMA(13/8/5) alignment, slope and mouth width.
- Awesome Oscillator (5/34) momentum confirmation.
- RSI(14) confirmation and ATR regime screening.
- A pullback toward the Alligator lines followed by a live M1 candle structure break.
- Candle-body/close-location checks and an ATR extension cap to reject late chasing.
- Minimum technical-confluence score remains 82/100. It is not a win probability.

All other M1 entry-strategy routers are no longer called by the live signal service. The M4 calculation below is a direction-context veto only; it is not a second entry strategy.

## M4 context filter and M1 signal

- Uses at least 50 completed M1 candles for the Alligator indicator history.
- Uses the currently forming M1 candle separately as a live trigger and rejects invalid or out-of-order forming OHLC.
- Aggregates visible completed M1 candles into UTC-aligned M4 context bars using the synchronized clock read from Quotex.
- The M4 context must have a clear direction and meet its context threshold. It must agree with the Alligator M1 direction; disagreement blocks the signal.
- The Alligator engine is the sole source of UP/DOWN entry candidates.
- The signal gate opens its candidate window eight seconds before the next M1 candle and finalizes between five and four seconds before the new candle. If the deadline or clock sync is missed, the minute is skipped; the app never publishes a late signal.

## Outcome learning

- Every locked Alligator signal is stored in the local paper journal for its target one-minute interval.
- After the target interval matures and a new closed candle is observed, WIN/LOSS outcomes update the Alligator evidence weights.
- Training is isolated by the active asset. Draws, pending signals, stale signals, unknown assets and records from other strategies are excluded.
- Learned weights begin affecting the Alligator score only after at least 25 resolved WIN/LOSS examples for that asset; influence is bounded to ±5 score points.
- This is online calibration of the Alligator evidence groups, not a guarantee of higher returns.

## Quotex clock and data limitations

- The app reads the visible UTC clock from the Quotex screenshot using OCR. At least two recent consistent reads are required.
- The app does not access official broker OHLC, order, payout, balance or settlement APIs.
- Candle OHLC is extracted from screen pixels and chart-relative coordinates. Zoom, scaling, overlays, missed candles and chart movement can affect extraction.
- Paper outcomes are inferred from chart-relative entry/exit values, not verified broker settlement records. A chart rescale between signal and outcome can distort the measured result.
- Only the currently visible asset is analyzed. Switch the selected chart in Quotex to analyze another asset.

## Build

Version: `16.0.0` (versionCode 36)  
Package: `com.quotexauto.vision`

GitHub Actions builds the debug APK and runs unit tests for every push.

Q-LENS is an analysis aid only. No strategy can guarantee the next one-minute candle. Validate behavior in a demo account before considering any real-money use.
