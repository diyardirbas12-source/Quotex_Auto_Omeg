# Q-ENGINE LIVE 62

Standalone Android live screen analyzer for Quotex. The application ID is com.quotexauto.livemax, so it can be installed alongside the older notification-reader app.

## What this app does

- Starts screen capture only after the user approves Android's MediaProjection prompt.
- Samples the visible chart continuously, approximately once every 850 ms.
- Detects red and green candle shapes from the captured chart pixels and estimates candle OHLC geometry.
- Uses one continuous adaptive analysis engine. It does not contain a menu of ten strategies or switch among separate strategy modules.
- Measures directional trend, moving-average alignment, momentum, price structure, candle body/wicks, volatility and level rejection as inputs to one setup score.
- Uses 62/100 as the minimum technical setup-score threshold.
- Requires two consecutive screen reads with the same direction before locking an alert.
- Keeps a confirmed alert unchanged until the end of the current M1 minute.
- Shows CALL, PUT or WAIT in a draggable floating panel over Quotex.
- Displays a foreground-service notification while screen capture is active.

## Important limits

The 62/100 value is an internal technical setup score. It is not a measured 62% win probability, a backtest result, or a profitability guarantee.

The first version estimates candle geometry from screen pixels. It does not read Quotex's internal market feed, browser DOM or account data. Results depend on screen resolution, chart theme, zoom, candle spacing, overlays and correct chart-region calibration. If candle detection quality or sample count is insufficient, it should show WAIT rather than fabricate an alert. The app needs visual testing on the target phone before real-money use.

The analyzer does not log in to Quotex, click Buy/Sell or place trades. All trading actions remain manual. Android requires the user to grant overlay permission and approve every new screen-capture session.

## Install / run

1. Download the GitHub Actions artifact named Q-ENGINE-LIVE-62-debug-apk.
2. Install the APK. Its application ID is com.quotexauto.livemax, separate from the older app.
3. Open Q-ENGINE LIVE 62 and grant floating-window permission.
4. Tap Start live screen analysis and approve Android's screen-capture prompt.
5. Open Quotex and leave the candlestick chart visible.
6. Adjust the horizontal chart-region slider so it includes the candles and excludes trading buttons and menus.
7. Check the detected candle count, visual quality and floating WAIT/CALL/PUT alert before any live testing.

## Build locally

Run: gradle --no-daemon :app:assembleDebug

APK output: app/build/outputs/apk/debug/app-debug.apk
