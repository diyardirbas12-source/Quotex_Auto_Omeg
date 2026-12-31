# Q-ENGINE LIVE 62

Standalone Android screen-analysis companion for Quotex. This branch builds a new app package with application ID com.quotexauto.livemax, so it can be installed alongside the existing QUOTEX AUTO Omega notification-reader app.

## Included in this branch

- Android MediaProjection screen capture started only after the user approves the Android system prompt.
- Continuous chart-region sampling, approximately one frame every 850 ms.
- Red/green candle-shape extraction from captured pixels. The right edge of the chart region can be adjusted in the app.
- Ten separately evaluated rule-based strategies:
  1. EMA Pullback
  2. Supertrend
  3. Alligator
  4. MACD Histogram
  5. Bollinger Bands Reversal
  6. RSI Mean Reversion
  7. Support / Resistance Rejection
  8. Bollinger Squeeze
  9. Donchian Breakout
  10. False Breakout / Liquidity Sweep
- AUTO ADAPTIVE regime selection: trend, range, or squeeze. Only strategies appropriate for the detected regime are eligible; strategies are not merged into one blended indicator.
- Minimum setup-score threshold: 62/100.
- Two consecutive screen reads are required before a signal is locked. The first accepted direction and strategy is not changed for the rest of the current M1 minute.
- Draggable floating panel above other apps.
- A visible foreground-service notification while screen capture is running.

## Important limits

The 62/100 value is a rule-based setup-quality threshold. It is not a measured 62% win probability, a backtest result, or a profitability guarantee. No market strategy can guarantee a win rate from a screen image alone.

This initial implementation estimates OHLC from chart pixels. It does not read Quotex's internal market feed, browser DOM, or account data. Results depend on screen resolution, chart theme, zoom, candle spacing, overlays, and correct chart-region calibration. If candle detection quality or sample count is insufficient, it should show WAIT rather than fabricate a signal. It requires live visual testing on the target phone before real-money use.

The analyzer does not log in to Quotex, click Buy/Sell, or place trades. All trading actions remain manual. Android requires the user to grant overlay permission and approve every new screen-capture session.

## Install / run

1. Build the debug APK from the GitHub Actions artifact named Q-ENGINE-LIVE-62-debug-apk.
2. Install the APK. Its application ID is com.quotexauto.livemax, separate from the older app.
3. Open Q-ENGINE LIVE 62 and grant the floating-window permission.
4. Tap Start live screen analysis and approve Android's screen-capture prompt.
5. Open Quotex and leave the candlestick chart visible. Adjust the horizontal chart-region slider if the detected candle count or visual quality is low.
6. Confirm that the floating panel is reading candles and showing WAIT or a locked CALL/PUT setup before testing further.

## Build locally

Open the repository in Android Studio or run: gradle --no-daemon :app:assembleDebug

The APK output path is app/build/outputs/apk/debug/app-debug.apk.
