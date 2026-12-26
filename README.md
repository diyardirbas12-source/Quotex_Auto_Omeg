# Q-LENS — Quotex Vision 2.9.0

Android M1 visual chart-analysis prototype. It reads visible candlestick colors and geometry from a user-shared screen. It does not receive official Quotex OHLC quotes, symbol metadata, or broker timestamps.

## 2.9.0 dual-strategy with stable ten-second signal lock

- The engine continues to show UP or DOWN whenever at least two internally consistent candles are readable. SCAN is reserved for missing, unreadable, or inconsistent chart data; forcing a direction from unusable pixels would fabricate a signal.
- The directional estimate combines three groups: multi-horizon trend (EMA 9/21/34/50 when warmed up, slope, DMI and price position), momentum (ROC 3/6/12, MACD histogram, RSI level/change), and price action (candle body, close location, recent body sequence and swing structure).
- Price features are normalized by estimated ATR. Short histories are explicitly penalized: under 20 candles, under 34 candles, and before EMA50 is available, the confluence score is reduced and the reason names the missing confirmation.
- The app gathers internal frame agreement during the final 20 seconds of the device-clock minute, then locks one direction when about 10 seconds remain before the next minute boundary.
- The lock uses up to seven recent screen analyses, requires at least four matching reads with a minimum confluence score of 60 for normal confirmation, and averages the agreeing scores rather than selecting the highest single frame.
- At the deadline, if full 4-of-7 agreement is unavailable, a majority fallback is allowed only with at least three valid reads and receives a confidence penalty. A tied or undersampled set is rejected rather than arbitrarily selecting a direction. It never changes the displayed direction from frame to frame during the trade.
- The locked UP/DOWN decision is prepared for the next one-minute interval and remains fixed through that interval. The app only changes it once, at the next pre-close lock. If no valid candle data exists at the boundary, it shows SCAN rather than carrying an expired signal forward.

## Independent second strategy

The 2.8.0 engine combines the existing multi-horizon EMA/DMI/RSI/MACD and candle-structure model with a separate regime-adaptive price-action vote:

- **12-candle Donchian breakout:** checks whether a completed candle closes beyond the previous 12-candle high/low with a meaningful body and close near the candle extreme.
- **EMA21 trend pullback:** in a directional regime, looks for a recent pullback into the EMA21 area followed by a same-direction recovery candle.
- **Range-edge rejection:** in a compressed/low-efficiency regime, looks for a long rejection wick at the recent 12-candle support/resistance boundary.
- The second strategy is not a copy of the RSI/MACD voting rules. When it agrees with the primary engine it adds a modest confluence adjustment; when it opposes it, the score is reduced. A strong independent setup can determine direction when the primary score is near-neutral.
- No second-strategy vote is invented when its setup is absent. The primary engine still presents its strongest UP/DOWN estimate when chart data is valid.

The extra strategy is a rule-based confirmation layer, not a trained model. Its addition has not been proven to improve live win rate. Do not interpret a higher confluence score as a win probability.

## Signal availability and score

The app does not stream changing UP/DOWN predictions to the visible interface during a trade. It displays a single locked UP or DOWN decision, set about 10 seconds before the next device-clock minute, and keeps that decision unchanged until the next lock. Numerical indicators shown in the dashboard are taken from the locked decision, not the continuously changing internal candidate. SCAN is reserved for missing, unreadable, or inconsistent data, or for startup before the first valid lock.

The displayed score is an indicator-confluence index, not a win probability, measured forecast accuracy, or guarantee of profit. More frequent UP/DOWN output does not imply better predictive accuracy. The strategy has not been validated against a sufficiently large, timestamp-aligned Quotex OHLC dataset.

## Screen-data and timing limitations

Candle OHLC data is approximated from screen pixels and relative chart geometry. Chart theme, zoom, layout, overlays, candle width, and scaling can affect extraction. This app does not fetch official Quotex market data or read the broker's server clock. The ten-second lock is based on the Android device clock, so it may not match the Quotex candle boundary exactly. A strategy filter cannot repair incorrectly detected candles or compensate for missing data.

The local paper journal is a visual simulation. It does not log in to Quotex, access a broker balance, place orders, or click Buy/Sell. Outcomes are estimated from successive detected candle coordinates, not exact broker settlement quotes or contract expiry. It does not model payout, execution delay, spread, rejected orders, or broker tie rules.

Use the signals on a demo account first. No strategy is proven profitable by these changes.


Package: `com.quotexauto.vision`  
Version: `2.9.0` (versionCode 21)
