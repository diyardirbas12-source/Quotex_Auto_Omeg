# Q-LENS 18.5.0 — Adaptive Five-Strategy M1 Router

Android visual-chart analyzer for the currently selected Quotex chart. It reads visible candle OHLC through Android MediaProjection and chart-image processing. It does not place orders and does not claim access to official broker OHLC or settlement data.

## M1 strategy system

The live M1 router uses **exactly five strategies and selects them automatically by market regime**. It admits only setups compatible with the current regime. Candle Sequence is part of Trend Continuation, not a sixth independent vote. A single qualified strategy may lead an entry when M4 context and the final candle trigger agree; a second independent strategy is not mandatory.

1. **Alligator Trend Continuation** — Bill Williams SMMA (13/8/5), Awesome Oscillator and RSI confirmation. Used only in a clearly classified trend.
2. **Trend Continuation + Candle Sequence** — EMA pullback continuation plus candle-sequence confirmation. In a mature trend both must agree; in transition/compression the sequence setup is the available continuation variant.
3. **Donchian ATR Breakout** — confirmed channel break with ATR quality checks; excluded from a mature range.
4. **False Breakout Filter** — completed-candle failure of a prior level with rejection back inside the range; used only in range/transition conditions.
5. **CHoCH Structure Shift** — change of character from completed-candle swing structure. A strong opposing result blocks entry.

The former 20-strategy matrix is now a **market-regime classifier only**. Its dormant strategy functions do not cast votes or enter the live candidate pool. The previous adaptive blend, multi-horizon composite and specialist library are not additional live router strategies.

No volume-dependent strategy is represented as volume-confirmed because the visible chart feed does not supply reliable volume data.

## M4 context engine

- The app still requires at least 50 completed M1 candles, mapped to synchronized Quotex UTC minute boundaries.
- M4 bars are built only from four consecutive, correctly aligned M1 candles. At least eight completed M4 bars are required for context classification.
- The M4 context classifies **trend, range, compression, transition and high volatility** using EMA spread/slope, path efficiency, recent M4 structure and relative ATR expansion/contraction.
- High-volatility M4 conditions are blocked. A directional M4 bias must also receive confirmation from recent completed M1 candles or a strong live M1 trigger.
- M4 is a context gate, not a stand-alone entry strategy. The final M1 trigger must still pass candle-quality, regime-fit and strategy-confluence checks.

## Conflict arbitration and result journal

- Only the five named strategies are admitted to the live candidate pool, and only when their market-regime assumptions fit.
- Trend Continuation and its Candle Sequence confirmation are one strategy. Alligator and Trend Continuation are collapsed into one trend-structure evidence family for independent-confirmation counting; related evidence cannot inflate confluence.
- One regime-matched M1 strategy may lead the setup; M4 direction and the final M1 candle quality remain required. Strategy identity may change between screen reads as the regime router adapts; the confirmation gate follows direction, not a frozen strategy name.
- Very strong opposing evidence (88/100 or higher) from an independent, applicable family blocks the setup. Moderate opposing evidence is recorded but does not automatically veto it.
- The minimum M1 strategy score is 76/100, the final technical score is 70/100, and M4 directional context must reach 62/100. The live gate requires 3 of 5 directionally consistent reads. These are engineering thresholds, not probabilities of winning.
- The local paper journal records the selected router strategy and resolves the next-minute outcome from subsequent visible chart values. It can compare observed chart outcomes by strategy, but it is **not** an official Quotex settlement record and does not independently prove profitability.

## Data integrity and validation hardening

- A signal is blocked until the visible pair and timeframe are each confirmed by two consistent OCR reads in the current capture session. Ambiguous or missing metadata, OCR failures and market changes clear the confirmation and discard pending estimates.
- Screen metadata recognizes M1–M30, H1, H4 and D1. A chart on M4/H4/D1 is not silently treated as M1.
- Visible M1 candles must have consistent horizontal spacing, including the forming candle. Missing or irregularly spaced candles are not assigned invented consecutive timestamps and cannot feed M4 aggregation.
- The signal engine also verifies each clock-minute rollover: the previous forming-candle track must become the newest closed candle while a different forming track appears. A stale, delayed, skipped or internally changing chart minute blocks signals, paper outcomes and screen-history archiving until alignment is re-established.
- Static chart pixels alone do not declare a freeze. The capture is classified as frozen only when the image remains unchanged and the visible Quotex UTC clock also stops synchronizing.
- CSV import requires an explicit file timeframe; the visible Quotex chart timeframe is shown as a reference but is not silently imposed on the imported file. Imported OHLC files are stored independently by asset and timeframe. Unsupported timeframes and raw/history mismatches are rejected. Legacy unlabelled per-asset files are not silently assumed to be M1; re-import them with an explicit timeframe.
- Asset-specific file, model and statistics keys include a stable SHA-256 identity suffix to prevent different symbols that sanitize to the same readable text from sharing storage.
- Timestamp continuity uses a narrow tolerance (the greater of 2 seconds or 1% of the timeframe). Walk-forward and training samples are excluded if any gap falls inside their 180-candle lookback.
- Re-imported M1 samples are deduplicated by asset and candle timestamp. A new qualifying CSV import replaces the previous imported CSV training set for that pair, and an imported row replaces a live sample at the same timestamp.
- Screen-derived M1 archive rows are stored only after the same closed-candle identity persists across two analyzed frames, with an estimated timestamp aligned to the visible Quotex UTC clock. These rows remain separate from imported CSV training data.
- Imported supervised-model training is restricted to M1. Legacy mixed-source rows and models without the current M1 data-contract marker are excluded. The current live router does not load the approved CSV model into its decision path; the CSV model report is a separate training/validation result and must not be interpreted as a live signal vote.
- CSV Walk-Forward results are a **baseline diagnostic**: they run the completed-candle StrategyEngine prefix and count only directions meeting the 82/100 baseline threshold. They do not execute the full live M4/M1 candidate router, forming-candle trigger, clock-rollover guard or five-second publication timing. Do not compare this accuracy directly with live paper-journal outcomes.
- Paper outcomes are bound first to the pre-entry candle, then to a distinct forming-candle track observed inside the exact target M1 minute. A missing or ambiguous target identity is marked stale rather than scored.
- Target-candle outcomes compare that candle's own open and close from the same captured frame, reducing false results caused by chart autoscaling between screenshots. These remain visual paper estimates, not broker settlement.
- Imported M1 model labels, CSV Walk-Forward scoring and the live paper journal now share the same target-bar direction rule: compare the target candle's open and close in that bar, classify bodies within 3% of its range as DRAW, and never use the previous candle close as the target entry.
- Pending rows from older journal versions that cannot prove the correct target candle are invalidated during migration.
- Paper outcomes with non-finite or geometrically invalid OHLC, invalid directions, stale target candles or unverified market metadata are not recorded as wins/losses.

## Timing, data and limitations

- The synchronized visible Quotex UTC clock is used for M4 alignment and the existing M1 signal-timing gate.
- OHLC is inferred from screen pixels and may be affected by zoom, scaling, overlays, missed candles and chart layout changes.
- The app does not connect to an official Quotex market-data, order, payout, balance or settlement API.
- Strategy scores require forward testing on the same asset and chart configuration. No indicator or combination can guarantee the next one-minute candle.

## Build

Version: `18.3.2` (versionCode 43)  
Package: `com.quotexauto.vision`

GitHub Actions builds the debug APK and runs unit tests for every push to this branch.

Validate the app on a demo account before considering any real-money use.
