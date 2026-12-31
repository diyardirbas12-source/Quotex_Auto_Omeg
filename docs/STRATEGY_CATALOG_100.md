# Q-ENGINE PRO — فهرس 100 استراتيجية مستقلة

الإصدار المستهدف: 25.0.0  
الفرع: `q-engine-pro-100-independent-strategies`

## معنى «استراتيجية مستقلة» في هذا المشروع

كل سطر في الفهرس مرتبط بمعرّف فريد وقاعدة قرار منفصلة داخل `IndependentStrategyMath.candidate()`. لا تجمع المنظومة اتجاهات الاستراتيجيات في تصويت واحد؛ يصنّف المحرك حالة السوق أولاً، يرشّح العائلة المناسبة، ثم يختار محركاً واحداً مؤهلاً. تأكيد الشمعة الجارية وفحص صلاحية البيانات مشتركان بين المحركات، بينما شروط الإعداد الفني خاصة بكل محرك. في تداول M1 ذي الانتهاء الثابت، انتهاء العقد عند نهاية الدقيقة هو نتيجة/Expiry موحدة، وليس وقف خسارة أو هدف سعر مستقل لكل استراتيجية.

الاستراتيجيات ليست مستقلة إحصائياً عن بعضها: كثير منها يستعمل OHLC نفسها، ولذلك قد تتشابه إشاراتها أو ترتبط أخطاؤها. تعدد القواعد لا يعني تنويع المخاطر أو ضمان ربح.

## الفهرس

| ID | الاستراتيجية | الحد الأدنى للشموع المغلقة | قاعدة مستقلة |
|---|---|---:|---|
| T01 | Donchian Trend Continuation | 35 | `DONCHIAN_TREND` |
| T02 | Supertrend ATR Continuation | 35 | `SUPERTREND_CONTINUATION` |
| T03 | Ichimoku Kumo Continuation | 55 | `ICHIMOKU_CLOUD` |
| T04 | ADX / DMI Directional Trend | 35 | `ADX_DMI` |
| T05 | MACD Zero-Line Continuation | 35 | `MACD_ZERO_LINE` |
| T06 | Parabolic SAR Continuation | 35 | `PARABOLIC_SAR` |
| T07 | Hull Moving Average Pullback | 35 | `HULL_PULLBACK` |
| T08 | Kaufman Adaptive MA Trend | 35 | `KAMA_TREND` |
| T09 | Linear Regression Slope Trend | 35 | `LINEAR_REGRESSION` |
| T10 | Keltner Channel Pullback | 35 | `KELTNER_PULLBACK` |
| R01 | RSI(2) Extreme Reversion | 35 | `RSI2_REVERSION` |
| R02 | Stochastic K/D Re-entry | 35 | `STOCHASTIC_REENTRY` |
| R03 | Williams %R Re-entry | 35 | `WILLIAMS_REENTRY` |
| R04 | CCI ±100 Re-entry | 35 | `CCI_REENTRY` |
| R05 | Z-Score Mean Reversion | 35 | `ZSCORE_REVERSION` |
| R06 | ATR Envelope Rejection | 35 | `ATR_ENVELOPE` |
| R07 | Classic Pivot Rejection | 35 | `PIVOT_REJECTION` |
| R08 | Donchian Midline Reversion | 35 | `DONCHIAN_MIDLINE` |
| R09 | Bollinger %B Re-entry | 35 | `BB_PERCENT_B` |
| R10 | Range-Edge Wick Rejection | 35 | `RANGE_WICK_REJECTION` |
| B01 | NR7 Range Expansion | 35 | `NR7_EXPANSION` |
| B02 | Bollinger Squeeze Release | 35 | `BB_SQUEEZE_RELEASE` |
| B03 | Keltner Squeeze Release | 35 | `KELTNER_SQUEEZE` |
| B04 | Inside-Bar Breakout | 35 | `INSIDE_BAR_BREAKOUT` |
| B05 | Micro-Triangle Breakout | 35 | `TRIANGLE_BREAKOUT` |
| B06 | Six-Bar Compression Breakout | 35 | `COMPRESSION_BREAKOUT` |
| B07 | Donchian 20-Bar Breakout | 35 | `DONCHIAN_BREAKOUT` |
| B08 | ATR Expansion Breakout | 35 | `ATR_EXPANSION` |
| B09 | Swing High / Low Breakout | 35 | `SWING_BREAKOUT` |
| B10 | Breakout Retest Continuation | 35 | `RANGE_RETEST` |
| V01 | RSI Price Divergence | 35 | `RSI_DIVERGENCE` |
| V02 | MACD Histogram Divergence | 35 | `MACD_DIVERGENCE` |
| V03 | Stochastic Divergence | 35 | `STOCH_DIVERGENCE` |
| V04 | CCI Price Divergence | 35 | `CCI_DIVERGENCE` |
| V05 | Failed Breakout Trap | 35 | `FAILED_BREAKOUT` |
| V06 | Liquidity-Sweep Reversal | 35 | `LIQUIDITY_SWEEP` |
| V07 | Engulfing Reversal | 35 | `ENGULFING_REVERSAL` |
| V08 | Morning / Evening Star | 35 | `MORNING_EVENING_STAR` |
| V09 | Tweezer Top / Bottom | 35 | `TWEEZER_REVERSAL` |
| V10 | Swing-Edge Pin Bar | 35 | `PINBAR_REVERSAL` |
| M01 | ROC Zero-Cross Momentum | 35 | `ROC_ZERO_CROSS` |
| M02 | MACD Histogram Acceleration | 35 | `MACD_HIST_ACCELERATION` |
| M03 | Three-Candle Momentum Sequence | 35 | `THREE_CANDLE_MOMENTUM` |
| M04 | Heikin-Ashi Trend Flip | 35 | `HEIKIN_ASHI_FLIP` |
| M05 | Marubozu Continuation | 35 | `MARUBOZU_CONTINUATION` |
| M06 | Three Soldiers / Three Crows | 35 | `THREE_SOLDIERS_CROWS` |
| M07 | Momentum Pullback Resume | 35 | `MOMENTUM_PULLBACK` |
| M08 | RSI Momentum Range Break | 35 | `RSI_MOMENTUM_BREAK` |
| M09 | Confirmed Fractal Breakout | 35 | `FRACTAL_BREAKOUT` |
| M10 | Candle-Body Expansion Sequence | 35 | `BODY_EXPANSION_SEQUENCE` |
| T11 | Aroon Trend Cross | 35 | `AROON_CROSS` |
| T12 | Vortex Directional Trend | 35 | `VORTEX_TREND` |
| T13 | DEMA Slope Continuation | 35 | `DEMA_TREND` |
| T14 | TEMA Trend Acceleration | 40 | `TEMA_TREND` |
| T15 | Chandelier Exit Continuation | 35 | `CHANDELIER_CONTINUATION` |
| T16 | Elder Ray Power Trend | 35 | `ELDER_RAY_POWER` |
| T17 | Vertical Horizontal Filter Trend | 35 | `VHF_TREND` |
| T18 | EMA Ribbon Fan Expansion | 40 | `MA_RIBBON_EXPANSION` |
| T19 | Detrended Price Oscillator Trend | 40 | `DPO_TREND` |
| T20 | EMA 8/21/55 Alignment | 60 | `EMA_8_21_55_ALIGNMENT` |
| R11 | DeMarker Re-entry | 35 | `DEMARKER_REENTRY` |
| R12 | Connors RSI Extreme Reversal | 35 | `CONNORS_RSI_EXTREME` |
| R13 | Stochastic RSI Re-entry | 35 | `STOCH_RSI_REENTRY` |
| R14 | Double Bollinger Re-entry | 35 | `DOUBLE_BB_REENTRY` |
| R15 | Median Price Z-Score Reversion | 35 | `MEDIAN_ZSCORE_REENTRY` |
| R16 | Chande Momentum Extreme Reversal | 35 | `CMO_EXTREME_REENTRY` |
| R17 | Fisher Transform Reversal | 35 | `FISHER_REVERSAL` |
| R18 | RSI Failure Swing | 40 | `RSI_FAILURE_SWING` |
| R19 | Regression Residual Reversion | 35 | `REGRESSION_RESIDUAL_REVERSION` |
| R20 | Low-Efficiency Range Fade | 35 | `EFFICIENCY_FADE` |
| B11 | NR4 Volatility Expansion | 35 | `NR4_BREAKOUT` |
| B12 | Rolling Opening-Range Breakout | 40 | `ROLLING_OPENING_RANGE_BREAK` |
| B13 | Three-Bar Compression Breakout | 35 | `THREE_BAR_COMPRESSION_BREAK` |
| B14 | ATR-Normalized Impulse Breakout | 35 | `ATR_IMPULSE_BREAK` |
| B15 | TTM Squeeze Release | 40 | `TTM_SQUEEZE_RELEASE` |
| B16 | Classic Pivot Resistance/Support Break | 35 | `CLASSIC_PIVOT_BREAK` |
| B17 | VHF Filtered Channel Breakout | 40 | `VHF_DONCHIAN_BREAK` |
| B18 | Donchian 10-Bar Breakout | 35 | `DONCHIAN_10_BREAK` |
| B19 | Confirmed Five-Bar Fractal Breakout | 40 | `CONFIRMED_FRACTAL_5_BREAK` |
| B20 | Outside-Bar Range Expansion | 35 | `OUTSIDE_BAR_EXPANSION` |
| V11 | Harami Reversal | 35 | `HARAMI_TURN` |
| V12 | Piercing Line / Dark Cloud Cover | 35 | `PIERCING_DARK_CLOUD` |
| V13 | Inverted Hammer / Hanging Man | 35 | `INVERTED_HAMMER_HANGING_MAN` |
| V14 | Dragonfly / Gravestone Doji | 35 | `DRAGONFLY_GRAVESTONE` |
| V15 | Kicker Reversal | 35 | `KICKER_REVERSAL` |
| V16 | Key Reversal Bar | 35 | `KEY_REVERSAL` |
| V17 | 2B Failed-Swing Reversal | 35 | `TWO_B_REVERSAL` |
| V18 | Railroad Tracks Reversal | 35 | `RAILROAD_TRACKS` |
| V19 | Three-Line Strike Reversal | 35 | `THREE_LINE_STRIKE` |
| V20 | Candle Exhaustion Deceleration | 35 | `EXHAUSTION_DECELERATION` |
| M11 | Chande Momentum Zero-Cross | 35 | `CMO_ZERO_CROSS` |
| M12 | True Strength Index Signal Cross | 40 | `TSI_SIGNAL_CROSS` |
| M13 | Ultimate Oscillator Momentum | 40 | `ULTIMATE_OSC_MOMENTUM` |
| M14 | Relative Vigor Index Cross | 35 | `RVI_SIGNAL_CROSS` |
| M15 | Percentage Price Oscillator Cross | 35 | `PPO_SIGNAL_CROSS` |
| M16 | DPO Momentum Zero-Cross | 40 | `DPO_MOMENTUM` |
| M17 | Elder Impulse System | 35 | `ELDER_IMPULSE` |
| M18 | Fisher Transform Momentum Cross | 35 | `FISHER_ZERO_CROSS` |
| M19 | ROC Acceleration | 35 | `ROC_ACCELERATION` |
| M20 | Choppiness-Filtered Channel Breakout | 40 | `CHOPPY_CHANNEL_BREAK` |

## تعريف عائلات الاستراتيجيات

### الاتجاه (20 محركاً)

- **T01 — Donchian Trend Continuation:** القاعدة البرمجية `DONCHIAN_TREND`، والحد الأدنى 35 شمعة مغلقة.
- **T02 — Supertrend ATR Continuation:** القاعدة البرمجية `SUPERTREND_CONTINUATION`، والحد الأدنى 35 شمعة مغلقة.
- **T03 — Ichimoku Kumo Continuation:** القاعدة البرمجية `ICHIMOKU_CLOUD`، والحد الأدنى 55 شمعة مغلقة.
- **T04 — ADX / DMI Directional Trend:** القاعدة البرمجية `ADX_DMI`، والحد الأدنى 35 شمعة مغلقة.
- **T05 — MACD Zero-Line Continuation:** القاعدة البرمجية `MACD_ZERO_LINE`، والحد الأدنى 35 شمعة مغلقة.
- **T06 — Parabolic SAR Continuation:** القاعدة البرمجية `PARABOLIC_SAR`، والحد الأدنى 35 شمعة مغلقة.
- **T07 — Hull Moving Average Pullback:** القاعدة البرمجية `HULL_PULLBACK`، والحد الأدنى 35 شمعة مغلقة.
- **T08 — Kaufman Adaptive MA Trend:** القاعدة البرمجية `KAMA_TREND`، والحد الأدنى 35 شمعة مغلقة.
- **T09 — Linear Regression Slope Trend:** القاعدة البرمجية `LINEAR_REGRESSION`، والحد الأدنى 35 شمعة مغلقة.
- **T10 — Keltner Channel Pullback:** القاعدة البرمجية `KELTNER_PULLBACK`، والحد الأدنى 35 شمعة مغلقة.
- **T11 — Aroon Trend Cross:** القاعدة البرمجية `AROON_CROSS`، والحد الأدنى 35 شمعة مغلقة.
- **T12 — Vortex Directional Trend:** القاعدة البرمجية `VORTEX_TREND`، والحد الأدنى 35 شمعة مغلقة.
- **T13 — DEMA Slope Continuation:** القاعدة البرمجية `DEMA_TREND`، والحد الأدنى 35 شمعة مغلقة.
- **T14 — TEMA Trend Acceleration:** القاعدة البرمجية `TEMA_TREND`، والحد الأدنى 40 شمعة مغلقة.
- **T15 — Chandelier Exit Continuation:** القاعدة البرمجية `CHANDELIER_CONTINUATION`، والحد الأدنى 35 شمعة مغلقة.
- **T16 — Elder Ray Power Trend:** القاعدة البرمجية `ELDER_RAY_POWER`، والحد الأدنى 35 شمعة مغلقة.
- **T17 — Vertical Horizontal Filter Trend:** القاعدة البرمجية `VHF_TREND`، والحد الأدنى 35 شمعة مغلقة.
- **T18 — EMA Ribbon Fan Expansion:** القاعدة البرمجية `MA_RIBBON_EXPANSION`، والحد الأدنى 40 شمعة مغلقة.
- **T19 — Detrended Price Oscillator Trend:** القاعدة البرمجية `DPO_TREND`، والحد الأدنى 40 شمعة مغلقة.
- **T20 — EMA 8/21/55 Alignment:** القاعدة البرمجية `EMA_8_21_55_ALIGNMENT`، والحد الأدنى 60 شمعة مغلقة.

### السوق العرضي / الارتداد (20 محركاً)

- **R01 — RSI(2) Extreme Reversion:** القاعدة البرمجية `RSI2_REVERSION`، والحد الأدنى 35 شمعة مغلقة.
- **R02 — Stochastic K/D Re-entry:** القاعدة البرمجية `STOCHASTIC_REENTRY`، والحد الأدنى 35 شمعة مغلقة.
- **R03 — Williams %R Re-entry:** القاعدة البرمجية `WILLIAMS_REENTRY`، والحد الأدنى 35 شمعة مغلقة.
- **R04 — CCI ±100 Re-entry:** القاعدة البرمجية `CCI_REENTRY`، والحد الأدنى 35 شمعة مغلقة.
- **R05 — Z-Score Mean Reversion:** القاعدة البرمجية `ZSCORE_REVERSION`، والحد الأدنى 35 شمعة مغلقة.
- **R06 — ATR Envelope Rejection:** القاعدة البرمجية `ATR_ENVELOPE`، والحد الأدنى 35 شمعة مغلقة.
- **R07 — Classic Pivot Rejection:** القاعدة البرمجية `PIVOT_REJECTION`، والحد الأدنى 35 شمعة مغلقة.
- **R08 — Donchian Midline Reversion:** القاعدة البرمجية `DONCHIAN_MIDLINE`، والحد الأدنى 35 شمعة مغلقة.
- **R09 — Bollinger %B Re-entry:** القاعدة البرمجية `BB_PERCENT_B`، والحد الأدنى 35 شمعة مغلقة.
- **R10 — Range-Edge Wick Rejection:** القاعدة البرمجية `RANGE_WICK_REJECTION`، والحد الأدنى 35 شمعة مغلقة.
- **R11 — DeMarker Re-entry:** القاعدة البرمجية `DEMARKER_REENTRY`، والحد الأدنى 35 شمعة مغلقة.
- **R12 — Connors RSI Extreme Reversal:** القاعدة البرمجية `CONNORS_RSI_EXTREME`، والحد الأدنى 35 شمعة مغلقة.
- **R13 — Stochastic RSI Re-entry:** القاعدة البرمجية `STOCH_RSI_REENTRY`، والحد الأدنى 35 شمعة مغلقة.
- **R14 — Double Bollinger Re-entry:** القاعدة البرمجية `DOUBLE_BB_REENTRY`، والحد الأدنى 35 شمعة مغلقة.
- **R15 — Median Price Z-Score Reversion:** القاعدة البرمجية `MEDIAN_ZSCORE_REENTRY`، والحد الأدنى 35 شمعة مغلقة.
- **R16 — Chande Momentum Extreme Reversal:** القاعدة البرمجية `CMO_EXTREME_REENTRY`، والحد الأدنى 35 شمعة مغلقة.
- **R17 — Fisher Transform Reversal:** القاعدة البرمجية `FISHER_REVERSAL`، والحد الأدنى 35 شمعة مغلقة.
- **R18 — RSI Failure Swing:** القاعدة البرمجية `RSI_FAILURE_SWING`، والحد الأدنى 40 شمعة مغلقة.
- **R19 — Regression Residual Reversion:** القاعدة البرمجية `REGRESSION_RESIDUAL_REVERSION`، والحد الأدنى 35 شمعة مغلقة.
- **R20 — Low-Efficiency Range Fade:** القاعدة البرمجية `EFFICIENCY_FADE`، والحد الأدنى 35 شمعة مغلقة.

### الاختراق والتوسع (20 محركاً)

- **B01 — NR7 Range Expansion:** القاعدة البرمجية `NR7_EXPANSION`، والحد الأدنى 35 شمعة مغلقة.
- **B02 — Bollinger Squeeze Release:** القاعدة البرمجية `BB_SQUEEZE_RELEASE`، والحد الأدنى 35 شمعة مغلقة.
- **B03 — Keltner Squeeze Release:** القاعدة البرمجية `KELTNER_SQUEEZE`، والحد الأدنى 35 شمعة مغلقة.
- **B04 — Inside-Bar Breakout:** القاعدة البرمجية `INSIDE_BAR_BREAKOUT`، والحد الأدنى 35 شمعة مغلقة.
- **B05 — Micro-Triangle Breakout:** القاعدة البرمجية `TRIANGLE_BREAKOUT`، والحد الأدنى 35 شمعة مغلقة.
- **B06 — Six-Bar Compression Breakout:** القاعدة البرمجية `COMPRESSION_BREAKOUT`، والحد الأدنى 35 شمعة مغلقة.
- **B07 — Donchian 20-Bar Breakout:** القاعدة البرمجية `DONCHIAN_BREAKOUT`، والحد الأدنى 35 شمعة مغلقة.
- **B08 — ATR Expansion Breakout:** القاعدة البرمجية `ATR_EXPANSION`، والحد الأدنى 35 شمعة مغلقة.
- **B09 — Swing High / Low Breakout:** القاعدة البرمجية `SWING_BREAKOUT`، والحد الأدنى 35 شمعة مغلقة.
- **B10 — Breakout Retest Continuation:** القاعدة البرمجية `RANGE_RETEST`، والحد الأدنى 35 شمعة مغلقة.
- **B11 — NR4 Volatility Expansion:** القاعدة البرمجية `NR4_BREAKOUT`، والحد الأدنى 35 شمعة مغلقة.
- **B12 — Rolling Opening-Range Breakout:** القاعدة البرمجية `ROLLING_OPENING_RANGE_BREAK`، والحد الأدنى 40 شمعة مغلقة.
- **B13 — Three-Bar Compression Breakout:** القاعدة البرمجية `THREE_BAR_COMPRESSION_BREAK`، والحد الأدنى 35 شمعة مغلقة.
- **B14 — ATR-Normalized Impulse Breakout:** القاعدة البرمجية `ATR_IMPULSE_BREAK`، والحد الأدنى 35 شمعة مغلقة.
- **B15 — TTM Squeeze Release:** القاعدة البرمجية `TTM_SQUEEZE_RELEASE`، والحد الأدنى 40 شمعة مغلقة.
- **B16 — Classic Pivot Resistance/Support Break:** القاعدة البرمجية `CLASSIC_PIVOT_BREAK`، والحد الأدنى 35 شمعة مغلقة.
- **B17 — VHF Filtered Channel Breakout:** القاعدة البرمجية `VHF_DONCHIAN_BREAK`، والحد الأدنى 40 شمعة مغلقة.
- **B18 — Donchian 10-Bar Breakout:** القاعدة البرمجية `DONCHIAN_10_BREAK`، والحد الأدنى 35 شمعة مغلقة.
- **B19 — Confirmed Five-Bar Fractal Breakout:** القاعدة البرمجية `CONFIRMED_FRACTAL_5_BREAK`، والحد الأدنى 40 شمعة مغلقة.
- **B20 — Outside-Bar Range Expansion:** القاعدة البرمجية `OUTSIDE_BAR_EXPANSION`، والحد الأدنى 35 شمعة مغلقة.

### الانعكاس (20 محركاً)

- **V01 — RSI Price Divergence:** القاعدة البرمجية `RSI_DIVERGENCE`، والحد الأدنى 35 شمعة مغلقة.
- **V02 — MACD Histogram Divergence:** القاعدة البرمجية `MACD_DIVERGENCE`، والحد الأدنى 35 شمعة مغلقة.
- **V03 — Stochastic Divergence:** القاعدة البرمجية `STOCH_DIVERGENCE`، والحد الأدنى 35 شمعة مغلقة.
- **V04 — CCI Price Divergence:** القاعدة البرمجية `CCI_DIVERGENCE`، والحد الأدنى 35 شمعة مغلقة.
- **V05 — Failed Breakout Trap:** القاعدة البرمجية `FAILED_BREAKOUT`، والحد الأدنى 35 شمعة مغلقة.
- **V06 — Liquidity-Sweep Reversal:** القاعدة البرمجية `LIQUIDITY_SWEEP`، والحد الأدنى 35 شمعة مغلقة.
- **V07 — Engulfing Reversal:** القاعدة البرمجية `ENGULFING_REVERSAL`، والحد الأدنى 35 شمعة مغلقة.
- **V08 — Morning / Evening Star:** القاعدة البرمجية `MORNING_EVENING_STAR`، والحد الأدنى 35 شمعة مغلقة.
- **V09 — Tweezer Top / Bottom:** القاعدة البرمجية `TWEEZER_REVERSAL`، والحد الأدنى 35 شمعة مغلقة.
- **V10 — Swing-Edge Pin Bar:** القاعدة البرمجية `PINBAR_REVERSAL`، والحد الأدنى 35 شمعة مغلقة.
- **V11 — Harami Reversal:** القاعدة البرمجية `HARAMI_TURN`، والحد الأدنى 35 شمعة مغلقة.
- **V12 — Piercing Line / Dark Cloud Cover:** القاعدة البرمجية `PIERCING_DARK_CLOUD`، والحد الأدنى 35 شمعة مغلقة.
- **V13 — Inverted Hammer / Hanging Man:** القاعدة البرمجية `INVERTED_HAMMER_HANGING_MAN`، والحد الأدنى 35 شمعة مغلقة.
- **V14 — Dragonfly / Gravestone Doji:** القاعدة البرمجية `DRAGONFLY_GRAVESTONE`، والحد الأدنى 35 شمعة مغلقة.
- **V15 — Kicker Reversal:** القاعدة البرمجية `KICKER_REVERSAL`، والحد الأدنى 35 شمعة مغلقة.
- **V16 — Key Reversal Bar:** القاعدة البرمجية `KEY_REVERSAL`، والحد الأدنى 35 شمعة مغلقة.
- **V17 — 2B Failed-Swing Reversal:** القاعدة البرمجية `TWO_B_REVERSAL`، والحد الأدنى 35 شمعة مغلقة.
- **V18 — Railroad Tracks Reversal:** القاعدة البرمجية `RAILROAD_TRACKS`، والحد الأدنى 35 شمعة مغلقة.
- **V19 — Three-Line Strike Reversal:** القاعدة البرمجية `THREE_LINE_STRIKE`، والحد الأدنى 35 شمعة مغلقة.
- **V20 — Candle Exhaustion Deceleration:** القاعدة البرمجية `EXHAUSTION_DECELERATION`، والحد الأدنى 35 شمعة مغلقة.

### الزخم (20 محركاً)

- **M01 — ROC Zero-Cross Momentum:** القاعدة البرمجية `ROC_ZERO_CROSS`، والحد الأدنى 35 شمعة مغلقة.
- **M02 — MACD Histogram Acceleration:** القاعدة البرمجية `MACD_HIST_ACCELERATION`، والحد الأدنى 35 شمعة مغلقة.
- **M03 — Three-Candle Momentum Sequence:** القاعدة البرمجية `THREE_CANDLE_MOMENTUM`، والحد الأدنى 35 شمعة مغلقة.
- **M04 — Heikin-Ashi Trend Flip:** القاعدة البرمجية `HEIKIN_ASHI_FLIP`، والحد الأدنى 35 شمعة مغلقة.
- **M05 — Marubozu Continuation:** القاعدة البرمجية `MARUBOZU_CONTINUATION`، والحد الأدنى 35 شمعة مغلقة.
- **M06 — Three Soldiers / Three Crows:** القاعدة البرمجية `THREE_SOLDIERS_CROWS`، والحد الأدنى 35 شمعة مغلقة.
- **M07 — Momentum Pullback Resume:** القاعدة البرمجية `MOMENTUM_PULLBACK`، والحد الأدنى 35 شمعة مغلقة.
- **M08 — RSI Momentum Range Break:** القاعدة البرمجية `RSI_MOMENTUM_BREAK`، والحد الأدنى 35 شمعة مغلقة.
- **M09 — Confirmed Fractal Breakout:** القاعدة البرمجية `FRACTAL_BREAKOUT`، والحد الأدنى 35 شمعة مغلقة.
- **M10 — Candle-Body Expansion Sequence:** القاعدة البرمجية `BODY_EXPANSION_SEQUENCE`، والحد الأدنى 35 شمعة مغلقة.
- **M11 — Chande Momentum Zero-Cross:** القاعدة البرمجية `CMO_ZERO_CROSS`، والحد الأدنى 35 شمعة مغلقة.
- **M12 — True Strength Index Signal Cross:** القاعدة البرمجية `TSI_SIGNAL_CROSS`، والحد الأدنى 40 شمعة مغلقة.
- **M13 — Ultimate Oscillator Momentum:** القاعدة البرمجية `ULTIMATE_OSC_MOMENTUM`، والحد الأدنى 40 شمعة مغلقة.
- **M14 — Relative Vigor Index Cross:** القاعدة البرمجية `RVI_SIGNAL_CROSS`، والحد الأدنى 35 شمعة مغلقة.
- **M15 — Percentage Price Oscillator Cross:** القاعدة البرمجية `PPO_SIGNAL_CROSS`، والحد الأدنى 35 شمعة مغلقة.
- **M16 — DPO Momentum Zero-Cross:** القاعدة البرمجية `DPO_MOMENTUM`، والحد الأدنى 40 شمعة مغلقة.
- **M17 — Elder Impulse System:** القاعدة البرمجية `ELDER_IMPULSE`، والحد الأدنى 35 شمعة مغلقة.
- **M18 — Fisher Transform Momentum Cross:** القاعدة البرمجية `FISHER_ZERO_CROSS`، والحد الأدنى 35 شمعة مغلقة.
- **M19 — ROC Acceleration:** القاعدة البرمجية `ROC_ACCELERATION`، والحد الأدنى 35 شمعة مغلقة.
- **M20 — Choppiness-Filtered Channel Breakout:** القاعدة البرمجية `CHOPPY_CHANNEL_BREAK`، والحد الأدنى 40 شمعة مغلقة.

## قواعد التشغيل المشتركة

1. تستخدم القاعدة الفنية تاريخ الشموع المغلقة فقط لتوليد الإعداد؛ لا يمرر محرك الاختبار شمعة الهدف إلى دالة التوقع.
2. عند التشغيل الحي، تمر النتيجة من تأكيد الشمعة الجارية، وصحة OHLC، وثبات هوية الشمعة، ومزامنة الساعة.
3. اختيار محرك واحد لا يعني دمج قواعده مع بقية المحركات. لا توجد موافقة إلزامية من 100 استراتيجية.
4. تعطيل أي ID يعزل هذا المحرك فقط. إذا لم يبق إعداد مؤهل في العائلة، يستعمل المسار الأساسي القديم عند دعمه، أو يظل WAIT.
5. يحتفظ المحرك بالنتائج حسب الزوج والاستراتيجية وحالة السوق. لا يُستخدم ترتيب الأداء إلا عندما يمتلك كل مرشح قابل للمقارنة 25 نتيجة حاسمة على الأقل في الزوج وحالة السوق نفسيهما؛ وإلا يكون الاختيار أولوية فهرس بعد تحقق الإعداد، ولا يقدّم بوصفه الأفضل إحصائياً.

## حدود الاختبار والبيانات

- الشموع المستخرجة من الشاشة هي تقديرات هندسية/لونية من بكسلات المخطط، وليست OHLC رسمية من خادم الوسيط.
- سياق M4 الذي يُركّب من أربع شموع M1 هو سياق اصطناعي محلي، وليس تغذية M4 مستقلة من Quotex.
- لا يجوز استخدام بيانات الشمعة المستهدفة أو أي شمعة لاحقة عند تكوين التوقع التاريخي.
- يجب فصل التدريب والمعايرة والاختبار النهائي زمنياً، مع تضمين العائد الصافي وفق نسبة الدفع الفعلية.
- لا يوجد في هذا المستودع ضمان ربحي أو نتائج اختبار حي مثبتة للاستراتيجيات المئة.


## Walk-forward reporting threshold

The three-way chronological report is withheld until a strategy has at least 50 completed historical signals. With the default 60% / 20% / 20% split, this leaves at least 10 outcomes in the final out-of-sample partition. Fewer signals are displayed as an insufficient sample, not as a performance result.
