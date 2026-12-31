# Q-LENS 23.3.15 — 53 Independent Quotex Strategies

This is an independently installable Android build for visual analysis of the visible Quotex chart. Its Android application ID is `com.quotexauto.visionalligator23`, which is distinct from Q-LENS 22.0.0 (`com.quotexauto.visionalligator`), Q-LENS 21.0.0 (`com.quotexauto.vision`) and the legacy Omega app (`com.quotexauto.omega`). It can therefore be installed alongside those builds.

## Strategy architecture

Q-LENS has **53 independent strategy engines**: the three existing engines (Alligator, EMA20/EMA40 and Bollinger Bands) plus 50 additional standalone strategies. The engines do not vote, average scores, or combine directional signals. The market classifier selects one family, then the router selects and evaluates one eligible strategy from that family. If no valid setup exists, the output remains SCAN.

### Existing engines retained

- Alligator trend continuation: SMMA(13/8/5), Awesome Oscillator, RSI, pullback and structure confirmation; its signal score floor is 74/100 and live candle body/close-position confirmation is moderately relaxed.
- EMA20/EMA40 trend pullback and continuation.
- Bollinger Bands range rejection and return.

### 50 new independent engines

**Trend continuation (10):** Donchian Trend Continuation; Supertrend ATR Continuation; Ichimoku Kumo Continuation; ADX/DMI Directional Trend; MACD Zero-Line Continuation; Parabolic SAR Continuation; Hull Moving Average Pullback; Kaufman Adaptive MA Trend; Linear Regression Slope Trend; Keltner Channel Pullback.

**Range / mean reversion (10):** RSI(2) Extreme Reversion; Stochastic K/D Re-entry; Williams %R Re-entry; CCI ±100 Re-entry; Z-Score Mean Reversion; ATR Envelope Rejection; Classic Pivot Rejection; Donchian Midline Reversion; Bollinger %B Re-entry; Range-Edge Wick Rejection.

**Breakout / volatility expansion (10):** NR7 Range Expansion; Bollinger Squeeze Release; Keltner Squeeze Release; Inside-Bar Breakout; Micro-Triangle Breakout; Six-Bar Compression Breakout; Donchian 20-Bar Breakout; ATR Expansion Breakout; Swing High/Low Breakout; Breakout Retest Continuation.

**Reversal / failed breakout (10):** RSI Price Divergence; MACD Histogram Divergence; Stochastic Divergence; CCI Price Divergence; Failed Breakout Trap; Liquidity-Sweep Reversal; Engulfing Reversal; Morning/Evening Star; Tweezer Top/Bottom; Swing-Edge Pin Bar.

**Momentum / candle structure (10):** ROC Zero-Cross Momentum; MACD Histogram Acceleration; Three-Candle Momentum Sequence; Heikin-Ashi Trend Flip; Marubozu Continuation; Three Soldiers/Three Crows; Momentum Pullback Resume; RSI Momentum Range Break; Confirmed Fractal Breakout; Candle-Body Expansion Sequence.

## Automatic market routing

The router classifies one of the following regimes:

- **Mature trend:** use Alligator when its maturity conditions are satisfied.
- **Other clear trend:** select one eligible trend engine; use EMA20/EMA40 only when no new standalone trend setup is eligible.
- **Stable range:** select one eligible range engine; use the original Bollinger engine only when no new range setup is eligible.
- **Breakout / volatility expansion:** select one breakout engine.
- **Reversal / failed breakout:** select one reversal engine.
- **Momentum sequence:** select one momentum engine.
- **Transitional, extreme-volatility or invalid visual data:** no strategy is activated and no signal is forced.

The router checks completed-candle setups in the selected family and keeps one engine selected while the live M1 candle is still forming. The live candle confirms that same engine; it does not decide whether the engine is visible in the panel. If a special family has no completed-candle setup, the router falls back to the base trend/range classification rather than leaving an otherwise classifiable market without an engine. The router does not collect votes from engines. The name of the one selected engine is shown in the live panel and stored in the paper journal. The 50 new engines use their own rule conditions and are not trained with another engine's outcomes.

## History and timing requirements

- Minimum router history: **40 closed M1 candles**.
- Ichimoku requires up to 52 bars; Alligator requires its own 40-bar closed-candle history.
- Up to 80 visible closed bars are retained for rules that need a wider context.
- A forming M1 candle is used only as the live confirmation candle; an incomplete confirmation results in SCAN. The confirmation tolerance was eased slightly (body ratio 0.18, directional close 0.54, live range 0.10–2.60 ATR; engine score floor 72/100). Alligator's score floor is now 74/100; its live candle body threshold is 0.25 and directional close threshold is 0.56/0.44.
- **Signal publication:** the candidate window opens 11 seconds before the next M1 boundary. The UP/DOWN signal is locked and shown only inside the final 5.0-to-4.5-second window before that boundary, using the synchronized visible Quotex UTC clock. The displayed entry time is the exact next M1 boundary.
- **No late signal:** if the five-second lock window is missed, the app skips that minute instead of publishing a delayed direction.
- **Engine-selection stability:** the same market regime and selected engine must remain stable for 2 consecutive visual reads within the M1 interval. A live entry still requires the selected engine's setup, a score of at least 65/100, and directional pressure of at least 18% across the last 3 closed M1 candles. Different strategies are never pooled or combined.
- The existing Quotex clock synchronization, pair/timeframe confirmation, chart-minute alignment and minute-boundary latch remain enabled. Once locked, the signal cannot change direction or strategy for that target minute.

## Quotex integration

1. Open Quotex and choose the asset.
2. Set the chart timeframe to M1 and keep the chart/UTC clock visible.
3. Open Q-LENS, grant Android screen-capture and overlay permissions, and start analysis.
4. Q-LENS reads chart pixels through Android MediaProjection, reconstructs visible candle geometry, verifies the visible asset/timeframe, aligns candles to the visible UTC clock, and shows the selected engine in its floating panel.

This is **screen-based integration**, not a direct broker API connection. The app does not receive authoritative broker OHLC, order-book, payout, settlement or balance data, and it does not place or manage orders.

## Device and build profile

- Package: `com.quotexauto.visionalligator23`
- Version: **23.1.0**, versionCode **54**
- ARM64 only, intended for the Infinix X6728 target.
- Capture target about 300 ms, subject to Android/device load. Pair/timeframe OCR rechecks are attempted every 3 seconds rather than every 5 seconds; two matching reads are still required.
- Image dimension cap 1024×2048; ImageReader queue of three buffers.
- Fixed-size history ring of three chart-only RGB_565 thumbnails capped at 420×760.
- R8 and resource shrinking enabled.
- GitHub Actions builds the APK and runs unit tests.

## Candle-vision correction in 23.2.0

The visual parser now separates connected pixels by bullish/bearish colour instead of merging adjacent red and green candle components. It also lowers the component pixel-area and confidence cut-offs slightly so narrow bodies and wick-heavy bars are less likely to be discarded. OHLC geometry validation, pair/timeframe checks, visible UTC clock checks, and same-engine 2-of-3 signal confirmation remain enabled. The fix is intended to improve extraction, not to manufacture signals.

## Signal gating correction in 23.3.0

The chart-analysis path no longer blocks UP/DOWN candidates solely because OCR cannot uniquely read the asset name from a watchlist. Asset verification remains required for pair-specific paper journaling. The app starts in its M1-only mode and checks that a new candle rolls over every minute; a uniquely detected non-M1 interval still disables M1 signals. Clock synchronization accepts UTC-labelled or unlabelled HH:mm:ss candidates. When a countdown timer is also visible, it selects the candidate whose offset remains stable across successive captures; a countdown alone cannot satisfy synchronization. This avoids requiring the literal text `UTC` while retaining ambiguity rejection.

## Validation and limitations

Unit tests verify the 50-engine registry, uniqueness of identifiers/names, family allocation, independent result naming and single-engine selection. Passing unit tests proves code-level behavior, not trading profitability.

Scores are rule-quality scores, **not calibrated win probabilities**. The app has not been validated on live Quotex market outcomes for each of the 50 new strategies. Screen scaling, chart zoom, redraws, OCR errors, capture delay, expiry timing, payout and market conditions can cause losses. Use a demo account and collect a meaningful out-of-sample paper journal before considering any real-money use. No signal is guaranteed.
