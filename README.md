# Q-LENS 14.0.0 — Adaptive Multi-Strategy M1

Android visual-chart analyzer for Quotex. The application reads only the chart currently selected by the user through Android MediaProjection. It does not connect to official broker OHLC/order/payout/settlement/balance APIs and never places trades.

## Adaptive strategy router

The app reads the last **50 closed M1 candles** and classifies the active market regime. It then selects one strategy family matched to that regime instead of combining every indicator into a single signal:

1. **Alligator trend continuation:** Alligator SMMA(13/8/5), Awesome Oscillator, DMI/ADX, pullback to the Alligator lines, and a short structure break.
2. **Bollinger range reversal:** Bollinger Bands, RSI(14), Stochastic(14), and a rejection candle after a band touch. This route is considered only when ADX indicates a weak/ranging market.
3. **Donchian + ATR breakout:** close beyond the prior 10-candle channel, ATR expansion, DMI, MACD, and candle-body confirmation.
4. **Bollinger squeeze breakout:** prior band-width compression followed by ATR expansion and a confirmed channel breakout.
5. **EMA/MACD momentum:** EMA(9/21/34) alignment, MACD acceleration, RSI, and agreement from the four-minute microstructure window.

Only the strategy appropriate to the classified regime is evaluated for an entry. When the regime is ambiguous, or the selected strategy does not meet the minimum **82/100 technical-confluence threshold**, the app keeps scanning. The score is a rule-alignment score, not a probability of success.

## Four-minute context and one-minute signal

- The full market classification uses the last **50 closed M1 bars**.
- The **last four M1 bars** form the four-minute confirmation window: the three most recent closed candles plus the currently forming candle when the chart detector can read it. Each strategy has its own direction/reversal/breakout checks against this short context.
- The model requires 50 valid closed M1 bars for its historical indicators; the currently forming bar is used separately as a live trigger, not counted among those 50 closed bars.
- A candidate is not an entry signal until the same direction is confirmed by repeated screen reads and locked by the timing gate. An invalid or out-of-order forming bar blocks entry.
- The one-minute entry is targeted for the **next M1 candle**. The timing gate opens its candidate window 12 seconds before the minute boundary and locks at approximately 10 seconds before it.
- This is not a separate four-minute chart feed; the four-minute context is the latest four closed one-minute bars taken from the visible M1 chart.

## Quotex clock discipline

- The app reads the visible UTC clock text from the Quotex screenshot using OCR.
- At least two recent, consistent OCR reads are required; the synchronization expires when the visible clock is no longer refreshed.
- The minute boundary, signal countdown, intended entry time, and one-minute expiry display use the synchronized Quotex-visible UTC time offset.
- When the clock is not synchronized, entry signals are hidden and publication is blocked. Android time is never treated as a substitute for a synchronized Quotex clock.
- This is visual clock synchronization, not a broker server API. Keep the UTC clock visible on the captured Quotex screen.

## Assets and data limits

- Strategy logic is asset-agnostic: it analyzes whichever instrument is currently shown on the chart.
- It cannot analyze multiple different charts simultaneously from one screenshot. Change the active instrument in Quotex to analyze another asset.
- Candle OHLC is extracted from screen pixels and normalized to the chart's visible vertical range. It is not official broker OHLC. Chart scaling, scrolling, colors, overlays, zoom, and low resolution can affect candle extraction.
- A clean chart with at least 50 readable closed candles is required.

## Paper tracking

The local paper journal records the actual strategy selected for each signal and separates adaptive-strategy results from the previous single-strategy version. Paper outcomes use chart-relative values and are not proof of expected profitability.

## Build

Version: `14.0.0` (versionCode 34)  
Package: `com.quotexauto.vision`

GitHub Actions builds the debug APK and runs unit tests for each push.

Q-LENS is an analysis aid only. No strategy can guarantee the next one-minute candle. Validate behavior in a demo account before considering any real-money use.
