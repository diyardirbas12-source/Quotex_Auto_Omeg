# Q-LENS 13.0.0 — M1 Alligator Strategy

Android visual-chart analyzer for Quotex. The application reads only the chart selected by the user through Android MediaProjection. It does not connect to official broker OHLC, order, payout, settlement, balance, or private APIs and never places trades.

## The only active strategy

**50 closed M1 candles → Alligator trend → Awesome Oscillator momentum → RSI and ATR filters → pullback and two-candle structure breakout.**

1. **Alligator:** median-price SMMA lines (Jaw 13, Teeth 8, Lips 5). A directional setup requires the lines to be correctly ordered, a sufficiently open Alligator mouth, and no meaningful contraction in the supporting lines.
2. **Momentum:** Awesome Oscillator (5,34) must be on the correct side of zero and retain directional momentum.
3. **RSI:** RSI(14) must support the direction while avoiding an extreme reading.
4. **Price structure:** price must pull back toward the Alligator lips/teeth, then a completed M1 candle must close beyond the prior two-candle range with a directional body.
5. **Volatility and extension:** ATR(14) must be within a reasonable range relative to the 50-candle baseline, and price must not be excessively extended from the Alligator.

The minimum technical-confluence score is **82/100**. This score measures rule alignment only; it is not a probability of success or a guarantee.

## Chart and data requirements

- Keep the currently selected Quotex chart on **M1**.
- Q-LENS reads the **last 50 closed M1 candles directly from the visible chart**. It does not aggregate M5 candles or wait to accumulate 250 new minutes.
- If fewer than 50 closed candles are visible, zoom the chart out until at least 50 are shown. If the screen detector still cannot read 50 valid bars, the app holds the signal.
- The same strategy is asset-agnostic: it analyzes whichever chart is currently open, without a hard-coded pair. The app cannot analyze several different charts simultaneously from one screenshot; switch the active instrument in Quotex to analyze another one.
- Generic separated symbols such as EUR/USD, XAU/USD, BTC/USDT, and US100/USD can be identified for journaling. If the screen shows multiple symbols at once, the OCR may mark the asset as ambiguous; keep the active chart title visible and collapse a watchlist if necessary.

## Entry timing

- The app uses OCR to synchronize to the UTC clock visible in Quotex.
- The candidate window opens near the end of the current M1 candle.
- A qualifying signal is locked approximately **10 seconds before** the next M1 candle starts.
- The displayed entry is the start of the next M1 candle; the paper expiry display is one minute later.
- OCR clock synchronization is not an official broker clock API. Verify the timestamp and behavior in a demo account.

## Visual-data limits

- Extracted candle OHLC values are chart-relative visual coordinates, not official Quotex prices.
- Browser zoom, chart scaling, scrolling, overlays, candle colors, and missing visual detections can affect the data.
- The 50 candles are read from a single screenshot frame, which avoids combining candles from different autoscaling ranges. The chart must display enough historical bars at readable resolution.
- The score is a technical filter, not an expected win rate. No accuracy or profit is guaranteed.

## Build

GitHub Actions builds the Android debug APK and runs local unit tests for each push. The APK is uploaded as a workflow artifact.

Package: `com.quotexauto.vision`  
Version: `13.0.0` (versionCode 33)

Q-LENS is an analysis aid only. Use a demo account for validation; binary options carry a high risk of loss.
