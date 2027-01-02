# Five-strategy validation gates

This independent build is expected to pass all of these gates before APK distribution:

- Android debug APK assembly.
- JVM unit tests for insufficient history, regime selection, Donchian close confirmation, false-breakout close-back-inside confirmation, and no-trade behavior.
- Android lint.
- Manual demo verification on the target device: screen sharing permission, chart crop, visible candle count, floating overlay, screen rotation, and stop/restart lifecycle.

A passing build verifies compilation and the automated tests only. It does not establish a profitable strategy or a live-market win rate. Screenshot-derived candles remain estimates and must be checked against the chart before use.

Additional classifier guard: a high sweep must close bearish, and a low sweep must close bullish. A wick alone does not switch the market regime.
