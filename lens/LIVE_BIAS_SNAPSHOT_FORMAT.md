# Live chart bias snapshots (0.6.5)

Quotex Lens records one visual snapshot when a valid pre-cycle alert is emitted. Each row represents the screen-derived feature vector and the visible chart state at that moment. It does **not** contain broker OHLC, tick data, or a verified Quotex price feed.

## CSV columns

- \`created_at\`: device timestamp when the row was collected (Unix milliseconds).
- \`cycle_end\`: the end time of the monitored cycle to which the later outcome is attached (Unix milliseconds).
- \`interval_seconds\`: configured chart interval.
- \`last_candle_direction\`: direction of the rightmost detected candle-like group. It may still be forming.
- \`trend_direction\`: stabilized visual bias across features derived from up to eight recent detected groups. \`WAIT\` is a valid state.
- \`strength_index\`: smoothed visual index from 0 to 100. It is not a probability, confidence calibration, accuracy score, or expected return.
- \`score\`: smoothed heuristic score used by the stabilizer; it is not a trained model output.
- \`quality\`, \`stability\`, \`candle_count\`: screen-parser quality and tracking diagnostics.
- \`features\`: the eight screen-derived numeric features used by the visual heuristic.
- \`outcome_label\`: blank until the later cycle outcome is recorded; 1 = UP, 0 = DOWN.
- \`label_source\`: \`manual\` is a user-entered label; \`visual_auto\` is a later screen-based estimate and is not verified market ground truth.

## Collection and model policy

The app stores at most 5,000 snapshots and exports them through **EXPORT PRE-CANDLE SNAPSHOTS CSV**. User-confirmed manual labels and automatic visual estimates remain distinguishable. Automatic visual estimates are screen-parser inferences, not verified broker outcomes, and are excluded from the live screen model's training set. Only user-confirmed outcomes count toward the minimum of 650 training labels (at least 150 per direction). The pre-candle UP/DOWN forecast remains blocked until the manually confirmed dataset passes the independent chronological validation gate.
