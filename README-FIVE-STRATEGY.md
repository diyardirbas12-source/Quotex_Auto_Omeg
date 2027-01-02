# Five Independent Strategy Engines

This standalone application implements exactly five rule-based engines:
Trend Following + Pullback, Support & Resistance Rejection, False Breakout / Liquidity Sweep, Bollinger Bands Squeeze, and Multi-Timeframe Analysis.

All entry patterns are implemented as isolated detectors and tested independently. The application does not include Williams Alligator or any previous strategy family.

The app reads chart pixels through Android MediaProjection, estimates closed OHLC candles, and displays a CALL/PUT/WAIT result in a floating overlay. M5 and M15 are derived by aggregating visible M1 candles; no broker-native market feed is available.

Automated checks cover debug APK assembly, JVM unit tests, and Android lint. A successful build validates software integration only; it is not evidence of profitable trading or a guaranteed win rate.
