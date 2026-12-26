# Quotex Lens for Android — 0.6.8

A local-only Android screen-analysis and manual-learning prototype. It observes a user-selected chart rectangle after explicit Android screen-capture consent.

## 0.3.0 changes

- Arabic-first interface with an English language toggle.
- Improved red/green candle-pixel classification using channel contrast and adaptive sampling.
- Visual quality estimate and relative support/resistance zones derived from repeated candle-extreme pixels.
- Eight bounded features retained for compatibility with the current local learning database.
- Frame-to-frame candle-group association records visual continuity and requires two consistent frames before a pre-cycle call is considered. It tracks pixel groups by horizontal position; it does not identify a real market candle.
- Stale-frame protection: a pre-cycle alert is suppressed when the latest usable chart frame is older than three seconds.
- Cycle timing extracted into a tested helper; a manual “sync at candle close” action aligns to the nearest local cycle boundary.
- Balanced-class logistic regression with regularization and bounded training-set size.
- A chronological 80/20 holdout report, when the time-ordered holdout contains enough examples from both classes.
- Pending-cycle de-duplication, database indexes, finite-number checks and a 5,000-row local sample cap.
- GitHub Actions runs JVM unit tests before packaging the debug APK.

## What it does

1. Requests MediaProjection consent before reading the display.
2. Captures the screen in a foreground service and analyses only the percentage rectangle configured by the user.
3. Detects red/green candle-like pixel groups from common chart themes.
4. Estimates recent direction, momentum, normalized range and repeated relative screen levels.
5. Collects cycle features and automatically inferred visual outcomes in a local SQLite database; manual confirmation remains available.
6. Retrains a small logistic-regression model on-device from automatic visual and manual outcomes after at least 650 eligible labels, including at least 150 per direction, and only enables next-candle output if the chronological holdout gate passes.
7. Reports recorded historical calls and a chronological holdout metric when enough data exists.
8. Exports labeled samples as CSV.

## Timing calibration

The cycle is aligned to the device Unix clock plus the configured offset. The sync button must be tapped at the exact visible candle-close instant. This only aligns the local cycle to the user's observed event; it does not read or authenticate with a broker's server clock. Verify alignment over multiple closes before relying on alerts.

## Known technical limits

- Pixel detection is heuristic and supports common red/green themes. Custom blue/white themes, anti-aliasing, overlays, zoom changes, low contrast and scrolling can degrade detection.
- A detected group is only a candle-like colored region. It is not a precise OHLC candle, price series, trade feed, volume, spread or tick history.
- Support/resistance values are percentages within the selected screen rectangle, not financial price levels.
- The model sees only eight visual features. It is not a neural network and has not been validated on broad multi-asset market data.
- The chronological holdout is a small internal check, not a fully independent market study. Live-call hit rate and Brier score depend on correct manual labels and the calls actually stored.
- Frame association can fail during chart scrolling or layout changes; it is a visual-stability check, not OHLC reconstruction.
- Device clock drift, delayed taps, app throttling, screen changes and broker UI updates can affect synchronization.
- The app does not connect to Quotex APIs, read credentials, click the broker UI, execute trades or manage money. It should not be used as a guarantee or as a basis for risking funds.

## Install and use

1. Download the QuotexLens-0.3.2-debug artifact from the latest successful GitHub Actions run on the quotex-lens-build branch.
2. Install on Android 8.0 or later.
3. Set the percentage rectangle around the visible chart and save.
4. Grant overlay permission and approve screen capture when prompted.
5. Keep the chart visible. Check that the analyzer reports a plausible candle count and visual quality.
6. Tap manual sync at the exact candle-close instant, then verify timing across several cycles.
7. After each full cycle has closed, label its actual direction using the UP or DOWN buttons.
8. Wait for the minimum balanced dataset and inspect the chronological holdout report before interpreting model output.

## Build

    gradle -p lens clean testDebugUnitTest assembleDebug

Debug APKs are not Play Store releases and are not signed with a production signing key.


## 0.4.0: visual history experiment
While screen monitoring is active, stable chart frames are scanned at most once per 30 seconds. Up to 12 historical targets per scan are inferred from candle colour, excluding the newest two groups. Inputs use only preceding groups. Exact feature/label duplicates among visual samples are rejected. These are weak labels, not verified Quotex OHLC or independent market observations. Similar overlapping windows may still be duplicated. No external Quotex dataset is bundled. The app does not know the asset identity; keep asset, timeframe, chart scale and theme fixed. A visual label can be wrong due to chart detection, colour conventions, or an unfinished candle. Visual samples are included in local training; chronological holdout metrics are disabled when any visual samples are present because overlapping history can leak information. Manual live-call results are separate and require correct outcome labels. The model remains experimental and no predictive advantage is established. CSV export includes a source column. The app does not execute trades.

## 0.5.0 — OHLC research pipeline
- Added an in-app HTTPS download for a public EURUSD 1-minute OHLCV reference sample and an Android document picker for user-supplied OHLC CSV files.
- Validates required columns, positive prices, candle OHLC invariants, monotonic timestamps, and contiguous one-minute feature windows.
- Builds next-candle direction labels from the following candle only; each feature vector uses candles that had already closed.
- Uses a chronological 70% train / 15% validation / 15% untouched final test split. Scaling is fitted only on the training partition. Reports accuracy, majority baseline and Brier score.
- Saves the OHLC research model separately. It is intentionally NOT used for the screen-pixel prediction model because pixel-derived features are not the same as OHLC-derived features.
- Visual pseudo-labels are excluded from supervised screen-model fitting. The screen model must be trained on manually recorded outcomes.
- Public sample provenance: getdata-finance / EURUSD 1m OHLCV sample, GitHub repository under MIT License. The repository README describes 189,634 1-minute rows spanning 2026-03-26 to 2026-09-25. The sample is ordinary EURUSD Forex data, NOT Quotex broker data and NOT OTC data. Its results cannot validate OTC predictions or other assets/timeframes. Attribution and license: https://github.com/getdata-finance/eurusd-1m-ohlcv-forex-historical-data
- The repository does not bundle the 17 MB sample; the app downloads it on the device. Network permission is used only for this HTTPS download.

A successful historical test does not establish a profitable binary-options strategy. No payout model, latency/slippage model, or Quotex server-time synchronization is included. Do not treat this research model as a live signal.

## 0.5.1 — independent Quotex OTC sample path
- Added a no-key OTCFeed public sandbox replay fetch for EURUSD_otc (fixed 11–13 Dec 2026 sample). It is explicitly marked as sandbox/non-live.
- Added optional direct HTTPS retrieval of closed 1-minute candles through an OTCFeed free API key for a user-selected symbol. The key is typed into the app, held only in memory for the request, and cleared from the field afterward; it is not written to app storage. Never enter Quotex passwords or session IDs.
- The provider is independent and not affiliated with Quotex. The free tier is delayed by 15 minutes, limited to up to 3 days of history, five symbols per day and has no live stream. The app does not use or require any paid tier.
- Candles are sorted chronologically, incomplete/forming bars are excluded, OHLC invariants are checked, and model windows crossing gaps are discarded. The report retains data-source provenance.
- The OTC research model is stored separately from the screen-pixel model and does not issue live signals. A 3-day sample may be insufficient to meet the 2,000-label minimum; in that case no trained research model is marked ready.
- OTCFeed documentation and free limits: https://otcfeed.com/docs and https://otcfeed.com/free-otc-data-api. OTCFeed states that Quotex does not publish a public OTC API; the service is third-party and its price feed is not an official broker guarantee.

## 0.5.2 — next-candle research estimate
When OHLC training succeeds, the report can show a research-only next 1-minute estimate. The final 15% is held out while the model is evaluated; only after test scoring are all historical labels used to refit the final research weights. The reported test score therefore belongs to the pre-refit model, not to the final refitted weights. Delayed historical output is not a live Quotex signal and does not establish an edge.

## Collected Quotex OTC sandbox sample — training run
A no-key GitHub Actions run successfully downloaded the independent provider's fixed Quotex-labelled EURUSD_otc 1-minute sandbox archive for 2026-12-11 through 2026-12-13:
- 3,386 complete, valid candles; no incomplete candles, invalid OHLC rows or duplicate timestamps were returned.
- 88 candidate feature windows crossed missing-minute gaps and were discarded.
- 3,244 next-candle examples remained: 1,597 UP and 1,647 DOWN.
- Chronological partitions: 70% fit, 15% validation, 15% final holdout.
- Validation accuracy 49.08%, versus 51.33% majority baseline; Brier 0.2522.
- Final holdout accuracy 50.72%, versus 52.98% majority baseline; Brier 0.2513. At a 55% confidence threshold only 13.55% of examples were selected and accuracy was 40.91%; no examples crossed 60% confidence.
- After refitting the final research weights on all 3,244 examples, the next-candle estimate was P(UP)=53.13%; this is not meaningful conviction.
- The research artifact is refit on all historical examples after the holdout metrics are scored. The test metrics above belong to the pre-refit model and are not an independent evaluation of the refitted weights.
- The sample is fixed sandbox data from an independent provider, not current live quotations and not an official Quotex API. It does not demonstrate a profitable edge.

The Actions artifact Quotex-OTC-Sandbox-Training contains the exact sample CSV, training report, model JSON (when the minimum sample count is met), and a README. The CSV is compatible with the Android OHLC file importer. The model JSON is research-only and cannot be loaded by the screen-pixel classifier.

## 0.5.4 — five-symbol Quotex OTC collector
- Added a one-tap OTCFeed free-tier batch downloader for five Quotex-labelled OTC symbols: EURUSD_otc, GBPUSD_otc, USDJPY_otc, USDPKR_otc and XAUUSD_otc. The user supplies their own OTCFeed free API key inside the app; the key is not persisted and is cleared from the field after the request.
- The batch is sequential and capped at five unique symbols to respect the documented free plan. It does not collect Pocket Option, forex or other broker symbols.
- Each symbol is validated, downloaded, gap-checked, and trained independently. A symbol never contributes labels to another pair's model. Reports and weights are stored under symbol-specific preferences; source CSVs are stored in the app's private files directory.
- Added ZIP export via Android's save dialog. The ZIP contains per-symbol CSV files, model weights when the training minimum is met, and per-symbol validation/test summaries.
- OTCFeed free API remains delayed by 15 minutes, limited to 3 days of history and five symbols per day. This is not a way to access years of history without a paid data plan or a different authorized data source.
- The prior public sandbox contains only one Quotex pair (EURUSD_otc), fixed to 11–13 Dec 2026. Other sandbox assets belong to Pocket Option or real Forex and must not be mixed into Quotex OTC training.
- This increases breadth across pairs, not the number of independent EURUSD observations. Models remain research-only; the previous EURUSD test was below the majority-class baseline. More candles do not guarantee any fixed improvement, let alone 100x accuracy.

## 0.5.5 — accumulated per-symbol archives and stricter validation
- The GitHub Actions public scan runs every six hours and discovers the provider's Quotex-labelled OTC symbols. It requests short no-key previews (not a historical API key and not live data), validates closed OHLC bars, and stores each symbol in its own cumulative CSV archive using UTC timestamp de-duplication. A GitHub Actions cache preserves the per-symbol CSVs between runs; each workflow artifact contains the current archive and provenance report.
- The no-key scan previously found 62 Quotex-labelled OTC symbols and downloaded 7,437 complete candles in one snapshot, around 120 minutes per symbol. This is breadth across symbols, not 7,437 independent examples for a single pair. Exploratory pooled modelling on this short sample scored 47.6% on the final timestamp holdout versus a 50.8% majority baseline; it was rejected and is not included in the live model.
- The app can import the multi-symbol scanner ZIP. It checks the OTCFeed manifest and the Quotex broker filter, rejects unrelated providers, merges each symbol separately into its local archive, then fits/evaluates each pair independently. It can also export all locally stored pair archives and model reports.
- The direct in-app collector now discovers the provider's top-coverage Quotex OTC symbols, keeps the user-selected symbol first, and fetches at most five symbols per request batch to respect the free plan. Per-pair local CSV archives accumulate unique timestamps over repeated imports/downloads; sandbox files remain separate.
- OHLC labels now use exact consecutive one-minute bars. Chronological training uses 70/15/15 partitions, with an eight-example embargo around boundaries to reduce overlapping-feature leakage. The final test model is fitted only on pre-test data; final research weights are refit on all rows only after the test score is recorded.
- The OHLC report shows a next-candle direction only as a research estimate. It is forced to WAIT unless the final holdout contains at least 500 examples, accuracy exceeds the majority baseline, Brier is below 0.25, and the 95% Wilson lower bound exceeds the baseline.
- The screen-pixel model is separate. It requires at least 650 eligible automatic/manual outcomes, at least 150 in each direction, a 100+ sample chronological holdout with at least 25 labels in each class, and strict accuracy/Brier/Wilson qualification. Eight observations around the validation boundary are purged because successive screen features overlap. Weak historical visual pseudo-labels remain excluded.
- More rows or more symbols do not imply more accuracy. The public previews remain short and delayed; long, current per-pair history still requires the user's authorized data-provider API key or another licensed data source. No official Quotex API, broker-time sync, trading execution, or profitability claim is implemented.


## 0.6.3 — embedded historical OTC research estimate
- Ran the repository's historical Quotex-labelled OTCFeed sandbox training workflow on 25 Dec 2026 and embedded the resulting logistic-regression weights in the Android app.
- Dataset: EURUSD_otc, 1-minute, fixed sandbox replay 11–13 Dec 2026; 3,386 complete candles and 3,244 usable next-candle labels (1,597 UP / 1,647 DOWN).
- Historical endpoint estimate from the fitted research model: UP, P(UP)=53.13%, calculated from the final 8 closed candles ending 13 Dec 2026 23:59 UTC.
- The model FAILED independent evaluation: final holdout n=479, accuracy 49.69%, majority baseline 53.03%, Brier 0.2509. It is not qualified, has no demonstrated predictive edge, and is not compatible with the live screen-pixel model.
- The app shows this estimate only as an explicitly labelled ARCHIVE / OLD DATA line in the floating overlay. The live Quotex screen signal remains separately gated and continues to show WAIT until its own model has 650 completed screen-labelled outcomes and passes its independent holdout.
- This is not a current Quotex prediction, not an official Quotex feed, and not a trade recommendation. It is included to make the historical model and its measured result visible in the Android interface without conflating it with live chart analysis.


## 0.6.4 — live chart direction in floating overlay
- Added a live visual trend estimator based only on the latest detected Quotex chart frame. It updates with the captured screen frames while Quotex remains visible and the foreground MediaProjection service is active.
- The collapsed floating overlay now shows LIVE CHART TREND: UP or DOWN plus a visual momentum index (0–100). The expanded overlay also shows the separate next-candle model status and the historical sandbox archive.
- At the five-second pre-open alert, if the 650-label screen model is not qualified, the notification continues to say WAIT for the next candle and also reports the current visible-chart trend as a separate observation. It explicitly states that this is not a forecast of the next candle.
- The visual trend estimator is a deterministic momentum summary of the last candle-direction features; its 0–100 value is an index, not a probability, confidence score, or measured accuracy.
- The embedded historical research run remains available as an archive reference only: fixed 11–13 Dec 2026 EURUSD_otc sample; 3,244 labels; its raw-OHLC holdout failed (49.69% vs 53.03% majority baseline; Brier 0.2509). It is not substituted into screen features.
- The live visual trend is refreshed only while a fresh, stable, sufficiently clear frame is visible. When Quotex is hidden, the frame is stale, or chart detection is unstable, the overlay shows WAIT rather than repeating an old direction.
- No live Quotex API, exact broker-time synchronization, trade execution, or profitability claim is implemented.


## 0.6.6 — automatic visual estimates separated from model labels
- The screen monitor continues to collect automatic visual outcome estimates after each eligible cycle. These remain marked as `auto` / `visual_auto` and are available in the local archive and CSV export.
- Automatic estimates are not broker-verified outcomes: the app infers direction from visible candle colours and screen positions. They are excluded from the live screen model's training set and do not count toward the 650-label minimum.
- Only outcomes explicitly confirmed by the user (`source=manual`) count toward the 650 training labels, the minimum 150 examples per direction, and the chronological holdout evaluation. The displayed live-call hit rate and Brier score now use those user-confirmed outcomes only.
- Existing version 4 model weights are invalidated on upgrade because they may have included automatic estimates. The model remains WAIT until the user-confirmed set is rebuilt and the independent holdout passes.
- Automatic collection is not disabled; it is retained as a separate audit stream. No automated visual label is represented as verified Quotex OHLC or official broker data.

 
## 0.6.7 — real-time visible chart direction alerts
- The stabilized live chart bias now produces a separate Android notification when it changes to a confirmed UP or DOWN direction. Three consecutive stabilized frames are still required by the existing live bias stabilizer.
- Live direction alerts use their own high-importance notification channel, separate from the five-second pre-cycle alert channel.
- A five-second notification cooldown prevents rapid alternating chart colours from creating notification spam; persistent opposite direction changes can alert after the cooldown.
- The main app status panel now shows the current live chart direction and its visual index, in addition to the floating overlay.
- These are screen-derived descriptions of the currently visible chart direction. They are not next-candle predictions, probabilities, verified OHLC, or evidence of trading edge. The next-candle model remains separately gated by 650 user-confirmed labels and chronological validation.


## 0.6.8 — automatic visual training

- Completed automatic visual outcomes (source=auto) now enter the screen-model training pool alongside manually confirmed outcomes. Weak historical source=visual pseudo-labels remain excluded.
- Automatic outcomes require at least four stable tracking frames, a tracking-stability score of 0.75 or higher, image quality of 0.75 or higher, four repeated direction observations spanning at least 900 ms, and a candle-position continuity check.
- Each pending forecast is tied to one unique local cycle boundary; if multiple unlabelled cycles are missed, the verifier discards them rather than reusing one current candle for several old forecasts.
- The model retrains automatically in a background executor after data batches and when the 650-label threshold is first reached. Further retraining is throttled; screen capture is not blocked by model fitting.
- The active training pool is the latest 2,000 eligible labels. Readiness still requires 650 labels, at least 150 UP and 150 DOWN, a chronological holdout with at least 100 examples and 25 per class, accuracy above the majority baseline, Brier below 0.25, and a 95% Wilson lower bound above baseline.
- Live-call hit rate and Brier remain calculated only from manually confirmed outcomes. Automatic labels are inferred from screen pixels; they are not broker-verified OHLC, exact close-time data, or proof of a predictive edge. If visual detection is wrong or chart timing is misaligned, the model can learn incorrect labels. A failed holdout keeps next-candle output at WAIT.
- Version 0.6.8 invalidates the previous manual-only model weights and retrains under the new source policy. It does not import outside data or connect to a Quotex API.

## Version 0.6.9 — smart chart detection and diagnostics

- Migrates the default portrait capture region to the chart area (11%, 14%, 87%, 67%) to avoid Quotex toolbars, the side menu and lower trade controls.
- Moves the floating Lens card to the top edge and starts collapsed; the card's live screen rectangle is masked from pixel analysis even when dragged over candles.
- Expands the maximum accepted candle-group width for mobile chart candles and rejects tiny fragments, thin horizontal trade lines and broad UI bars.
- Reports the actual detected candle-group count even when fewer than four are found; the signal gate separately requires six visible candles.
- Shows plain-language WAIT reasons and background automatic-training status.
- Keeps inferred visual outcomes clearly distinguished from manually confirmed outcomes. Visual estimates are not broker-verified OHLC and do not establish predictive accuracy.
