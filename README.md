# Q-LENS 15.0.0 — M4-Guided Multi-Strategy M1

Android visual-chart analyzer for Quotex. The application reads only the chart currently selected by the user through Android MediaProjection. It does not connect to official broker OHLC/order/payout/settlement/balance APIs and never places trades.

## Adaptive multi-strategy router

The app retains the former M1 Alligator engine and existing multi-horizon/price-action engines, and adds a regime-adaptive M1 router. It evaluates a pool of strategy families and does not average every indicator indiscriminately.

Existing M1 strategy engines retained and evaluated:
1. Adaptive M1 family router: Alligator continuation, Bollinger/RSI/Stochastic reversal, Donchian/ATR breakout, Bollinger squeeze breakout, and EMA/MACD momentum.
2. Legacy dedicated M1 Alligator + Awesome Oscillator + RSI engine.
3. M1 Multi-Horizon engine: EMA 9/21/34/50, DMI/ADX, RSI, MACD, price action, RegimeAdaptiveStrategy, AdvancedMarketAnalytics, and market structure.

Added specialist M1 strategies:
1. Keltner/EMA pullback continuation.
2. Fibonacci 38.2–61.8% retracement continuation.
3. Parabolic SAR continuation with EMA alignment.
4. Engulfing rejection at support/resistance.
5. Inside-bar expansion breakout.
6. Ichimoku cloud continuation (requires at least 52 completed M1 candles for this family).

## Four-minute context and one-minute signal

- The market-context filter aggregates completed four-minute bars from four consecutive visible M1 candles. The aggregation is aligned to the minute boundaries derived from the synchronized Quotex UTC clock.
- At least six complete M4 bars are required by the retained M4 trend engine. With a normal 50-candle M1 history, the app can usually construct enough complete M4 buckets, subject to chart readability and alignment.
- The M4 trend must produce a directional result with a minimum context score before any M1 strategy can be selected.
- M1 candidate strategies must agree with the M4 direction. At least two distinct M1 strategy engines must support the same direction, and a strong opposing candidate or detected false breakout blocks the entry.
- The router ranks eligible strategies, selects the best-fitting M1 setup for the current regime, and calculates a final technical-confluence score. The minimum entry threshold remains 82/100. This score is not a probability of success.
- The six specialist strategies run only when their own pattern conditions are met. Ichimoku is skipped until 52 completed candles are available; the other M1 families can operate with the normal 50-candle sample.
- The M4 bars are locally aggregated from screen-derived M1 OHLC. The app does not receive historical broker candle timestamps or official broker OHLC. Their minute sequence is anchored to the visible synchronized Quotex UTC clock, so chart gaps or missed visual candles can still affect aggregation.
- The one-minute entry remains targeted for the next M1 candle. The visible current candle is a provisional trigger and is never counted among the 50 closed historical candles.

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

The local paper journal records the selected strategy under the existing Adaptive strategy namespace, preserving the journal's active-strategy filter while distinguishing the actual M1 strategy selected by the router. Paper outcomes use chart-relative values and are not proof of expected profitability.

## Build

Version: `15.0.0` (versionCode 35)  
Package: `com.quotexauto.vision`

GitHub Actions builds the debug APK and runs unit tests for each push.

Q-LENS is an analysis aid only. No strategy can guarantee the next one-minute candle. Validate behavior in a demo account before considering any real-money use.
