# Q-LENS 18.3.2 — M4 Context + M1 Data Integrity

Android visual-chart analyzer for the currently selected Quotex chart. It reads visible candle OHLC through Android MediaProjection and chart-image processing. It does not place orders and does not claim access to official broker OHLC or settlement data.

## M1 strategy system

The 20-strategy matrix classifies the M1 market regime before evaluating candidates. It does not run every strategy as an unconditional vote.

### Trend regime
1. EMA Ribbon Pullback (EMA 9/21/34).
2. MACD Zero-Line Continuation.
3. DMI/ADX Directional Drive.
4. ATR SuperTrend Continuation.
5. ROC Acceleration Continuation.

### Compression / transition regime
6. Donchian 20 Breakout.
7. Bollinger Squeeze Breakout.
8. Keltner Channel Expansion.
9. ATR Expansion Breakout.
10. NR7 Range Expansion.

### Range regime
11. Bollinger Band Re-entry.
12. RSI-2 Mean Reversion.
13. Williams %R Reversal.
14. CCI ±100 Re-entry.
15. Stochastic 14-3 Reversal.
16. Rolling Pivot Rejection.
17. Swing Pin-Bar Rejection.
18. Three-Candle Star Reversal.
19. Double Top/Bottom Neckline.
20. Liquidity Sweep Reversal.

The previous Adaptive M1 engine, multi-horizon analytics, Alligator strategy and six specialist setups remain active where their assumptions fit. The following price-action specialists are now integrated into the same router:

- **M1 Trend Continuation:** EMA9/21/34 alignment, EMA21 slope, a recent pullback toward EMA21, and a non-extended M1 continuation trigger. It is eligible only in the M1 trend regime and shares the existing trend-structure evidence family.
- **Candle Sequence Analysis:** reads four completed M1 candles for directional progress and higher-lows/lower-highs, then requires the forming M1 candle to break the sequence boundary with a strong close. It is used in trend, transition and compression conditions, not in the middle of a range.
- **False Breakout Filter:** confirms a failed break of the prior 20 completed M1 candles, with a close back inside the range and a rejection wick. It uses completed candles only; the active candle cannot prematurely trigger the filter. Its evidence is merged with the price-level/liquidity-reversal family so the same sweep is not counted twice.
- **Change of Character (CHoCH):** detects a break against the preceding swing structure using confirmed pivots and completed M1 bars. A strong opposing CHoCH is retained as opposing evidence and blocks an entry rather than being ignored.

No volume-dependent strategy is represented as volume-confirmed because the visible chart feed does not supply reliable volume data.

## M4 context engine

- The app still requires at least 50 completed M1 candles, mapped to synchronized Quotex UTC minute boundaries.
- M4 bars are built only from four consecutive, correctly aligned M1 candles. At least eight completed M4 bars are required for context classification.
- The M4 context classifies **trend, range, compression, transition and high volatility** using EMA spread/slope, path efficiency, recent M4 structure and relative ATR expansion/contraction.
- High-volatility M4 conditions are blocked. A directional M4 bias must also receive confirmation from recent completed M1 candles or a strong live M1 trigger.
- M4 is a context gate, not a stand-alone entry strategy. The final M1 trigger must still pass candle-quality, regime-fit and strategy-confluence checks.

## Conflict arbitration and result journal

- Only strategies applicable to the currently classified M1 regime are admitted to the candidate pool.
- Similar indicators share canonical evidence families. Trend Continuation is grouped with existing trend-structure engines; failed breakouts share the price-level/liquidity family; composites cannot count as independent confirmation of their own components.
- At least two independent M1 evidence families must support the M4 direction. Any strong, regime-applicable independent family supporting the opposite direction blocks the setup.
- A strong disagreement between independent market-regime classifiers, M4 direction/context and completed-candle structure blocks the signal until the evidence aligns.
- The score threshold remains 82/100. It is a technical-confluence score, not a probability of winning.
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
