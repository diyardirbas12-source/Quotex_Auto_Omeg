# Q-LENS — Quotex Vision 1.5.0

Android screen-based chart-analysis prototype with one simple M1 entry setup.

## The only active setup: EMA 9/21 + RSI

The app generates UP when:
- EMA 9 is above EMA 21.
- The latest closed candle closes above EMA 9.
- RSI(14) is at or above 50 and below 75.
- The latest closed candle is bullish (green).

The app generates DOWN when:
- EMA 9 is below EMA 21.
- The latest closed candle closes below EMA 9.
- RSI(14) is below 50 and at or above 25.
- The latest closed candle is bearish (red).

MACD is optional supporting information only. It can add a small amount to the confluence score but never blocks an otherwise valid signal. ADX, Bollinger bands, pullback windows, breakout rules and multiple strategy routing are not used as entry gates.

If a required direction condition is missing, the app shows WAIT and a brief reason. It needs 30 detected closed candles before evaluating the setup.

## Signal score

The number out of 100 is a rule-based condition-confluence score, not a win probability. A WAIT reading can exceed 50 when most conditions point in one direction, but remains below 70. UP/DOWN signals start at 70. This number is not a forecast accuracy estimate.

## Floating panel

The live panel starts as a compact chip so it does not cover Quotex's pair selector or trade controls. Tap the chip or the + icon to expand it. Drag the Q-LENS header to move it. Tap − to collapse it again. The panel remains collapsed as new screen frames arrive; it does not reopen itself on every analysis frame.

## Important limits

The app reads chart colors and candle geometry from the shared screen. It does not get official broker OHLC quotes, symbol metadata, or broker timestamps. Chart theme, zoom, layout, overlays and screen scaling can affect extraction. It cannot change the selected Quotex pair itself: select the pair in Quotex, and Q-LENS analyzes the visible chart.

The paper journal is an internal visual simulation. It does not log in to Quotex, access the broker's demo balance, place orders, or click Buy/Sell. Outcomes are estimated from successive closed-candle chart coordinates, not exact broker settlement or expiry quotes. The journal does not model payout, execution delay, spread, rejected orders, or broker-specific tie rules.

No strategy is proven profitable by this software. Validate it on a demo account and collect a sufficiently large out-of-sample sample before considering any real-money use.
