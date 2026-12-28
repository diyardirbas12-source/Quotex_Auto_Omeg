# Q-LENS 12.0.0 — Single M5/M1 Strategy

Android visual-chart analyzer for Quotex. The application reads only the chart selected by the user through Android MediaProjection. It does not connect to Quotex OHLC, order, payout, settlement, balance, or private APIs and never places trades.

## The only active strategy

**M5 trend → M1 support/resistance retest → M1 rejection → momentum and volatility confirmation.**

1. **Trend:** EMA20 and EMA50 on completed M5 candles. EMA20 must be above EMA50 with a positive slope and price above EMA20 for UP; the inverse is required for DOWN.
2. **Support/resistance:** a repeated M1 pivot zone with at least two touches must be retested and held.
3. **Price action:** the forming M1 candle must show a directional rejection wick and a close in the appropriate part of its range.
4. **Momentum:** RSI(14) must confirm direction without entering the defined extreme range.
5. **MACD:** MACD(12,26,9) line, signal line and histogram must align with the M5 trend; histogram momentum must not be fading.
6. **Volatility:** ATR(14) filters unusually quiet or unstable conditions on M5 and M1.

The technical-confluence score uses these weights: trend 20, support/resistance 20, candle rejection 20, momentum 15, MACD 10, RSI 10, and ATR 5. The minimum score is a filter, **not** a probability of success.

## Chart and warm-up requirements

- Keep the Quotex chart on **M1**.
- M5 candles are aggregated internally from five consecutive M1 bars.
- EMA50 on M5 requires **50 completed M5 candles**, equivalent to approximately **250 consecutive M1 candles**.
- At startup, Q-LENS seeds its local M1 history from visible closed candles, then appends the newest closed M1 candle once per minute.
- The history is session-local and screen-derived. A fresh capture session starts a new warm-up. Missing minutes are not fabricated; a data gap forces the strategy to wait for a new continuous history.
- The app requires repeated reads agreeing on the same direction. If no valid setup exists by the signal deadline, that minute is skipped.

## Entry timing

- The app synchronizes to the UTC clock visible in the Quotex screenshot using OCR samples.
- The candidate window opens near the end of the current M1 candle.
- A qualifying signal is locked approximately **10 seconds before** the next M1 candle starts.
- The displayed entry is the start of the next M1 candle, and the paper expiry display is one minute later.
- OCR clock synchronization is not an official broker clock API. Verify the timestamp and behavior in a demo account.

## Visual-data limits

- Extracted candle OHLC values are chart-relative visual coordinates, not official Quotex prices.
- Browser zoom, chart scaling, scrolling, overlays, candle colors, and missing visual detections can affect the data.
- The local M1 archive assumes the screen chart remains on M1 and that consecutive visible candle positions correspond to consecutive minutes.
- Because values are derived from screenshots, changes in vertical autoscaling can distort continuity between archived candles. Keep the chart scale stable where possible.
- Support/resistance is estimated from visible pivot clusters; it is not order-book data.
- The score is a technical filter, not an expected win rate. No accuracy or profit is guaranteed.

## Build

GitHub Actions builds the Android debug APK and runs local unit tests for each push. The APK is uploaded as a workflow artifact.

Package: `com.quotexauto.vision`  
Version: `12.0.0` (versionCode 32)

Q-LENS is an analysis aid only. Use a demo account for validation; binary options carry a high risk of loss.
