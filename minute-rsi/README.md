# Minute RSI 1.3 — Free M1 Quotex Analyzer

Android application for reading closed one-minute candles and applying a deterministic technical-analysis rule set. The app does not log in to Quotex and does not place trades.

## Free data mode

This version uses the independent OTCFeed candle API. It removes the OTCharts paid live-stream dependency and uses a free API key.

- Create a free key at https://otcfeed.com/signup. The provider currently advertises the free key without requiring a payment card.
- Request candle data on demand using the refresh button. The free tier does **not** provide a continuous streaming connection, so the app does not claim to generate a new signal every minute in the background.
- Current advertised free-tier limits: up to 5 different symbols per day, 50 requests per day, and candle history up to 3 days. Provider limits can change; check the provider's dashboard and documentation before use.
- The app displays the remaining daily request quota when the API response provides it. The symbol limit is enforced by the provider.
- No paid AI model, subscription, ad SDK, in-app purchase, or paid data plan is integrated into the app.

The app itself is free. A free OTCFeed account and API key are required to obtain external market data. OTCFeed is independent of Quotex and is not an official Quotex API.

## Analysis

- Uses completed 1-minute candles only. Incomplete candles are discarded.
- Validates OHLC values and requires consecutive one-minute timestamps before producing a result.
- Calculates RSI(14), EMA(9), EMA(21), MACD histogram, ATR(14), and approximate 20-candle support/resistance.
- Displays UP, DOWN, or WAIT with the reasons and indicator agreement.
- The historical test requests the maximum available recent history in one request and requires at least 710 consecutive completed candles: 60 warm-up candles plus 650 forward decision windows.
- If the free three-day history does not contain 710 consecutive completed candles for the selected symbol, the test stops and displays the actual candle count. It never fills gaps with fabricated candles or invents test results.

## Test interpretation

Each historical decision uses candles available up to that decision time. The next candle is used only to score the outcome. The report includes signals, wins, losses, ties, WAIT decisions, decisive win rate, maximum drawdown, maximum losing streak, and an illustrative net result assuming a fixed 80% payout.

The 80% payout is a what-if calculation, not a quoted live payout. The backtest does not reproduce execution price, spread, latency, payout changes, slippage, or broker settlement rules. It is strategy evaluation, not machine-learning training and not proof of future profitability.

## Setup

1. Create a free OTCFeed account and copy the API key.
2. Install the APK, paste the key into the app, and choose a Quotex symbol such as `EURUSD_otc`.
3. Press **تحديث الشموع وتحليل آخر إغلاق** to fetch and analyze the latest available closed candles.
4. Press **تشغيل اختبار 650 فرصة** to evaluate the available historical candles. This succeeds only when at least 710 consecutive completed M1 candles are available.

## Build

From the `minute-rsi` directory:

```bash
gradle --no-daemon clean testDebugUnitTest assembleDebug
```

GitHub Actions builds the debug APK on pushes to `quotex-market-rsi` and uploads it as the `Minute-RSI-APK` artifact.

Package: `com.minute.rsi`  
Version: `1.3` (versionCode 4)
