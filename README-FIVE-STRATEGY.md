# Five Strategy Quotex — Standalone Android build

Independent Android companion for visible Quotex M1 chart analysis. Package ID: `com.quotexauto.fivestrat`.

## Five independent engines and their entry patterns

### 1) Williams Alligator
- Awakening: expansion from a previously narrow Alligator mouth.
- Teeth pullback: price tests the teeth line and closes back with the aligned trend.
- Re-entry: price reclaims the lips after moving back inside the mouth.
- Jaw breakout: close crosses the jaw in the direction of an already aligned and sloping Alligator.
- Lips/teeth cross: confirmed Lips/Teeth crossover with the jaw in alignment.
- Continuation: directional close beyond the lips without excessive extension.

### 2) EMA Pullback
- EMA20 pullback: retest and close back on the trend side of EMA20.
- EMA50 reclaim: recover EMA50 after a pullback, with EMA20/EMA50 still aligned.
- Cross retest: retest EMA20 following a recent EMA20/EMA50 crossover.

### 3) Bollinger Bands
- Outer-band rejection: wick tests an outer band and the candle closes back inside.
- Mid-band reclaim: close crosses the middle band while price remains inside the envelope.
- Squeeze release: a contracted bandwidth expands with a close outside the prior band.

### 4) Donchian Channel
- Channel close breakout: candle closes outside the previous 20-candle high/low channel.
- Breakout retest: a prior candle breaks the channel, then price retests and closes back beyond that level.
- Squeeze expansion: a close-confirmed breakout after a relatively narrow Donchian channel.

### 5) False Breakout / Swing Sweep
- Swing failure: one closed candle sweeps a recent swing and closes back inside.
- Equal-level sweep: wick crosses a cluster of near-equal highs/lows and closes back inside.
- Two-candle confirmation: a sweep candle is followed by a separate candle confirming rejection beyond the sweep candle's body.

## Isolation and adoption policy

- Each entry pattern has an independently callable detector. Engine evaluation considers only its own pattern candidates and selects one of them; no pattern imports a result from another strategy.
- The market-regime router still selects exactly one engine: strong trend, orderly trend, range, confirmed breakout, or sweep. It does not merge outputs, use majority voting, or silently fall back to another engine.
- A selected engine may reject all of its own patterns; in that case the result remains WAIT and reports why.
- Only completed candles are evaluated. The newest visible candle is excluded.
- Signal decisions are locked to the last four closed candles' OHLC fingerprint. Repeated screen frames therefore do not flicker a locked signal into WAIT.
- A same-direction cooldown reduces back-to-back duplicate entries.
- Modes: active (64), balanced (69), selective (76). These are setup-quality thresholds, not win probabilities.

## Automated tests

GitHub Actions runs:
- `:app:assembleDebug`
- `:app:testDebugUnitTest`
- `:app:lintDebug`

The expanded pattern tests call each new detector independently using synthetic OHLC cases and include rejection cases for invalid data. Synthetic tests validate rule behavior and compile-time integration; they do not prove profitability or live-market accuracy.

## Screen-reading limits

The app uses Android MediaProjection and local pixel/color geometry to estimate OHLC from the visible chart. It does **not** connect to Quotex's internal feed or verify broker prices. It cannot reliably identify the asset name, payout, spread, expiry execution, or trading result. The chart region and candle colors must be correct, and at least 56 visible candles are needed.

Because screenshot-derived prices are relative coordinates rather than broker-native OHLC, signals are experimental decision aids, not confirmed predictions. No win-rate is claimed. Validate with demo data and out-of-sample testing before considering real funds.

No paid API or external market-data service is included.
