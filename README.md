# Q-LENS — Quotex Vision

An Android screen-based chart reader that calculates RSI, EMA and MACD locally and shows a floating status panel.

## What it does
- Requests Android screen-capture consent for each analysis session.
- Runs screen capture in a foreground MediaProjection service.
- Displays a floating UP / DOWN / WAIT panel over other apps.
- Detects red and green candle-shaped pixel groups in the central chart region.
- Calculates RSI(14), EMA(9/21) and MACD(12/26/9) without model training.
- Requires at least 40 closed candles and agreement from all three indicators before showing UP or DOWN.
- Processes frames on-device. The app does not need an account login, external API, cloud model, or Internet permission.
- Does not place trades or interact with Quotex buttons.

## Build
Open this branch in Android Studio or use the GitHub Actions workflow named Q-Lens Android APK. The debug APK is uploaded as a workflow artifact.

Branch: quotex-vision-indicators

## Setup on Android
1. Install the APK and open Q-LENS.
2. Grant its floating-window permission.
3. Open Quotex and display the 1-minute chart.
4. Return to Q-LENS and start live analysis.
5. Approve the Android screen-capture prompt. When the system offers app-only capture, select the Quotex window.
6. Keep the chart visible and zoom out until at least 41 candles are visible.

Android may stop a capture session if the user revokes permission or the source app ends sharing. Start a new session to resume.

## Important accuracy limits
This is a visual prototype, not a direct Quotex market-data integration. It reads candle colors and pixel positions from the screen; it does not receive Quotex's original OHLC values, exact prices, asset symbol, or exchange timestamps. RSI, EMA and MACD are therefore estimates derived from screen coordinates, not verified platform indicator values. The last visible candle is excluded because it is usually still forming.

The current detector scans a fixed central portion of the screen and relies on red/green candle colors. It can miss candles when the chart layout, zoom, colors, theme, orientation, or overlays differ. It must show WAIT when too few candles are detected. Do not treat any UP/DOWN output as a guarantee or as evidence of a profitable strategy. Test it in a demo environment and compare its readings with the platform before considering any real-money use.

Q-LENS does not provide a verified predictive edge. Past chart patterns and technical indicators cannot guarantee the direction of the next one-minute candle.
