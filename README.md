# Q-LENS — Quotex Vision 1.6.0

Android screen-based chart-analysis prototype with one simple M1 entry setup and a one-shot signal publication schedule.

## The only active setup: EMA 9/21 + RSI

The app generates UP when:
- EMA 9 is above EMA 21.
- The latest evaluated candle closes above EMA 9.
- RSI(14) is at or above 50.
- The latest evaluated candle is bullish (green).

The app generates DOWN when:
- EMA 9 is below EMA 21.
- The latest evaluated candle closes below EMA 9.
- RSI(14) is below 50.
- The latest evaluated candle is bearish (red).

MACD is optional supporting information only. It never blocks an otherwise valid signal.

## One signal publication per minute

Q-LENS no longer publishes a freshly recalculated UP/DOWN result on every captured frame. It evaluates a candidate once in the final 2,000 milliseconds before each local one-minute wall-clock boundary. The candidate includes the currently forming candle and is then latched unchanged until the next scheduled publication window.

The timing gate is based on the Android device clock, not a broker timestamp or an OCR read of Quotex's countdown. It is therefore an approximation: phone clock drift, capture delays, a chart interval other than M1, or a broker clock offset can move the actual publication time. It cannot guarantee exact synchronization to Quotex's server or an exact two-second lead in every session.

If there is no valid UP/DOWN candidate in the publication window, WAIT is latched for that interval. The app does not force an entry.

## Signal score

The number out of 100 is a rule-based condition-confluence score, not a win probability. A WAIT reading can exceed 50 when most conditions point in one direction, but remains below 70. UP/DOWN signals start at 70. This number is not a forecast accuracy estimate.

## Floating panel

The live panel starts as a compact chip so it does not cover Quotex's pair selector or trade controls. Tap the chip or the + icon to expand it. Drag the Q-LENS header to move it. Tap − to collapse it again.

## Important limits

The app reads chart colors and candle geometry from the shared screen. It does not get official broker OHLC quotes, symbol metadata, or broker timestamps. Chart theme, zoom, layout, overlays and screen scaling can affect extraction. It cannot change the selected Quotex pair itself: select the pair in Quotex, and Q-LENS analyzes the visible chart.

The paper journal is an internal visual simulation. It does not log in to Quotex, access the broker's demo balance, place orders, or click Buy/Sell. Outcomes are estimated from successive closed-candle chart coordinates, not exact broker settlement or expiry quotes. The journal does not model payout, execution delay, spread, rejected orders, or broker-specific tie rules.

No strategy is proven profitable by this software. Validate it on a demo account and collect a sufficiently large out-of-sample sample before considering any real-money use.
