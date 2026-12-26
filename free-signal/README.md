# Free Signal Analyzer 1.0

A standalone Android application that calculates RSI, EMA and MACD locally from imported OHLC candles.

## Free and offline

- No API key, account, subscription, paid service, advertising SDK, in-app purchase or network permission.
- No machine-learning model and no training stage.
- Candle parsing, indicator calculations and signal rules run locally on the Android phone.
- Analysis works without an internet connection.

## Important data limitation

This app does **not** connect to Quotex and does not fetch Quotex OTC prices. Quotex OTC prices are broker-specific; a free public feed cannot be assumed to match them. Import an M1 OHLC CSV only when its source and instrument match the exact asset you want to analyze. A mismatch makes the analysis irrelevant to the Quotex chart.

The app deliberately avoids unofficial Quotex endpoints, account credentials, session cookies and private APIs.

## CSV format

Use a CSV file with these columns (header spelling is case-insensitive):

~~~csv
time,open,high,low,close
1735200000,1.10000,1.10100,1.09900,1.10050
1735200060,1.10050,1.10120,1.10010,1.10100
~~~

- time can be Unix seconds, Unix milliseconds, or an ISO-8601 timestamp.
- timestamp, date and datetime are accepted as alternative time column names.
- Comma- and semicolon-separated files are accepted.
- At least 60 completed, consecutive 1-minute candles are required.
- The CSV can also be pasted into the app.

## Technical rules

- RSI: Wilder RSI(14).
- EMA: EMA(9) and EMA(21).
- MACD: (12, 26, 9), including line, signal and histogram.
- Direction: UP, DOWN or WAIT, based on fixed indicator-agreement rules.
- Gaps, duplicates, malformed OHLC values, insufficient history and an unclosed last candle are rejected.

The rules are deterministic. No accuracy or future win rate is claimed. UP/DOWN are technical conditions, not predictions guaranteed to be correct or profitable. Test against the exact data feed you intend to use before risking money.

## Build

From this directory:

~~~bash
gradle --no-daemon clean testDebugUnitTest assembleDebug
~~~

Package: com.freeanalyzer.app  
Version: 1.0
