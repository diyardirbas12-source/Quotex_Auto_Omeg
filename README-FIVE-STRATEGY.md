# Five Strategy Quotex — Standalone Android build

A separate Android companion for reading visible Quotex M1 candles and showing a floating CALL / PUT / WAIT panel. Package ID: `com.quotexauto.fivestrat`.

## Independent strategy engines

1. **Williams Alligator** — strong, orderly trend structure and continuation / pullback patterns.
2. **EMA Pullback** — retest of EMA20 in an EMA20/EMA50 trend.
3. **Bollinger Bands Reversal** — rejection at an outer band in a range regime, with a short RSI filter.
4. **Donchian Breakout** — close-confirmed breakout beyond the previous 20-candle channel.
5. **False Breakout / Swing Sweep** — wick sweep of a prior swing level followed by a close back inside.

## Router and signal handling

- A separate regime classifier selects exactly one engine: strong trend, orderly trend, range, confirmed breakout, or sweep. It does not merge indicator outputs, use majority voting, or silently fall back to another engine.
- The selected engine can still reject the setup; in that case the result remains WAIT and reports why.
- Only completed candles are evaluated. The newest visible candle is excluded.
- Signal decisions are locked to the last four closed candles' OHLC fingerprint. Repeated screen frames therefore do not flicker a locked signal into WAIT.
- A same-direction cooldown reduces back-to-back duplicate entries.
- Modes: active (64), balanced (69), selective (76). These values are setup-quality thresholds, not win probabilities.
- Unit tests cover insufficient history, regime selection, breakout boundaries, sweep confirmation, and no-trade behavior.

## Screen reading and limitations

The app uses Android MediaProjection and local pixel/color geometry to estimate candle OHLC from the visible chart. It does **not** connect to Quotex's internal feed or verify broker prices. It cannot reliably identify the asset name, payout, spread, expiry execution, or trading result. The chart region and candle colors must be correct, and at least 56 visible candles are needed.

Because screenshot-derived prices are relative coordinates rather than broker-native OHLC, these signals are experimental decision aids, not confirmed predictions. No win-rate is claimed. Validate with demo data and out-of-sample testing before considering real funds.

## Build

GitHub Actions runs:
- `:app:assembleDebug`
- `:app:testDebugUnitTest`
- `:app:lintDebug`

Artifact: `Five-Strategy-Quotex-1.0.0-debug-apk`.

No paid API or external market-data service is included.
