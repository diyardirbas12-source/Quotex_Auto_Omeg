package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.roundToInt

/**
 * Twenty additional OHLC-only M1 strategies.
 *
 * The matrix first classifies the current market regime, then evaluates only
 * strategies designed for that regime. Indicators use the historical prefix;
 * the final bar is only the trigger. No volume or broker feed is fabricated.
 */
internal object M1AdvancedStrategyMatrix {
    const val STRATEGY_COUNT = 20
    val STRATEGY_NAMES = listOf(
        "EMA Ribbon Pullback",
        "MACD Zero-Line Continuation",
        "DMI/ADX Directional Drive",
        "ATR SuperTrend Continuation",
        "ROC Acceleration Continuation",
        "Donchian 20 Breakout",
        "Bollinger Squeeze Breakout",
        "Keltner Channel Expansion",
        "ATR Expansion Breakout",
        "NR7 Range Expansion",
        "Bollinger Band Re-entry",
        "RSI-2 Mean Reversion",
        "Williams %R Reversal",
        "CCI ±100 Re-entry",
        "Stochastic 14-3 Reversal",
        "Rolling Pivot Rejection",
        "Swing Pin-Bar Rejection",
        "Three-Candle Star Reversal",
        "Double Top/Bottom Neckline",
        "Liquidity Sweep Reversal"
    )

    enum class Regime(val key: String, val label: String) {
        TREND("TREND", "اتجاه واضح"),
        COMPRESSION("COMPRESSION", "انضغاط قبل حركة محتملة"),
        RANGE("RANGE", "سوق عرضي"),
        TRANSITION("TRANSITION", "مرحلة انتقالية"),
        HIGH_VOLATILITY("HIGH_VOLATILITY", "تذبذب مرتفع — حجب الإشارات"),
        INSUFFICIENT("INSUFFICIENT", "بيانات غير كافية")
    }

    data class Vote(
        val direction: String,
        val score: Int,
        val name: String,
        val reason: String,
        val evidenceGroup: String,
        val regime: String
    )

    data class Analysis(
        val regime: Regime,
        val atrRatio: Double,
        val efficiency: Double,
        val adx: Double,
        val votes: List<Vote>,
        val evaluatedStrategies: Int = STRATEGY_COUNT
    )

    private data class Dmi(val plus: Double, val minus: Double, val adx: Double)
    private data class Bands(val upper: Double, val middle: Double, val lower: Double, val width: Double)
    private data class SuperTrend(val line: Double, val direction: String)

    fun evaluate(bars: List<VisualCandle>): Analysis {
        if (bars.size < 36 || !bars.all(::valid)) {
            return Analysis(Regime.INSUFFICIENT, 1.0, 0.0, 0.0, emptyList())
        }

        val history = bars.dropLast(1)
        val trigger = bars.last()
        if (history.size < 35) {
            return Analysis(Regime.INSUFFICIENT, 1.0, 0.0, 0.0, emptyList())
        }

        val closes = history.map { it.close }
        val atr = atr(history, 14).coerceAtLeast(1e-9)
        val shortAtr = atr(history.takeLast(8), 7).coerceAtLeast(1e-9)
        val baselineAtr = atr(history.takeLast(30), 29).coerceAtLeast(1e-9)
        val atrRatio = shortAtr / baselineAtr
        val efficiency = efficiency(closes, 10)
        val dmi = dmi(history, 14)
        val e9 = ema(closes, 9)
        val e21 = ema(closes, 21)
        val e34 = ema(closes, 34)
        val spread = abs(e9.last() - e21.last()) / atr
        val currentBands = bollinger(closes, 20)
        val previousWidths = (20..(closes.size - 1)).mapNotNull { end ->
            bollinger(closes.subList(0, end), 20)?.width
        }.takeLast(12)
        val priorSqueeze = previousWidths.isNotEmpty() &&
            currentBands != null &&
            previousWidths.last() <= (previousWidths.average() * 0.82)

        val regime = when {
            atrRatio >= 1.90 -> Regime.HIGH_VOLATILITY
            dmi.adx >= 22.0 && efficiency >= 0.34 && spread >= 0.08 -> Regime.TREND
            priorSqueeze && atrRatio <= 0.98 -> Regime.COMPRESSION
            dmi.adx <= 19.0 && efficiency <= 0.27 -> Regime.RANGE
            else -> Regime.TRANSITION
        }

        if (regime == Regime.HIGH_VOLATILITY || regime == Regime.INSUFFICIENT) {
            return Analysis(regime, atrRatio, efficiency, dmi.adx, emptyList())
        }

        val votes = mutableListOf<Vote>()
        when (regime) {
            Regime.TREND -> {
                emaRibbonPullback(history, trigger, atr)?.let(votes::add)             // 1
                macdZeroLineContinuation(history, trigger, atr)?.let(votes::add)      // 2
                dmiDirectionalDrive(history, trigger, dmi)?.let(votes::add)           // 3
                superTrendContinuation(history, trigger)?.let(votes::add)             // 4
                rocAcceleration(history, trigger, atr)?.let(votes::add)               // 5
            }
            Regime.COMPRESSION -> {
                donchianBreakout(history, trigger, atr)?.let(votes::add)              // 6
                bollingerSqueezeBreakout(history, trigger, atr)?.let(votes::add)     // 7
                keltnerExpansionBreakout(history, trigger, atr)?.let(votes::add)     // 8
                atrExpansionBreakout(history, trigger, atr)?.let(votes::add)         // 9
                narrowRangeSevenBreakout(history, trigger, atr)?.let(votes::add)     // 10
            }
            Regime.RANGE -> {
                bollingerReentry(history, trigger, atr)?.let(votes::add)              // 11
                rsiTwoReversal(history, trigger)?.let(votes::add)                     // 12
                williamsReversal(history, trigger)?.let(votes::add)                   // 13
                cciReentry(history, trigger)?.let(votes::add)                         // 14
                stochasticReversal(history, trigger)?.let(votes::add)                 // 15
                rollingPivotRejection(history, trigger, atr)?.let(votes::add)        // 16
                swingPinbarRejection(history, trigger, atr)?.let(votes::add)          // 17
                threeCandleReversal(history, trigger)?.let(votes::add)                // 18
                doubleTopBottomBreak(history, trigger, atr)?.let(votes::add)         // 19
                liquiditySweepReversal(history, trigger, atr)?.let(votes::add)       // 20
            }
            Regime.TRANSITION -> {
                donchianBreakout(history, trigger, atr)?.let(votes::add)
                bollingerSqueezeBreakout(history, trigger, atr)?.let(votes::add)
                keltnerExpansionBreakout(history, trigger, atr)?.let(votes::add)
                atrExpansionBreakout(history, trigger, atr)?.let(votes::add)
                narrowRangeSevenBreakout(history, trigger, atr)?.let(votes::add)
                rollingPivotRejection(history, trigger, atr)?.let(votes::add)
                swingPinbarRejection(history, trigger, atr)?.let(votes::add)
                threeCandleReversal(history, trigger)?.let(votes::add)
                doubleTopBottomBreak(history, trigger, atr)?.let(votes::add)
                liquiditySweepReversal(history, trigger, atr)?.let(votes::add)
            }
            else -> Unit
        }

        return Analysis(
            regime = regime,
            atrRatio = atrRatio,
            efficiency = efficiency,
            adx = dmi.adx,
            votes = votes.distinctBy { it.name }.map { it.copy(regime = regime.key) }
        )
    }

    private fun emaRibbonPullback(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val closes = bars.map { it.close }
        val e9 = ema(closes, 9)
        val e21 = ema(closes, 21)
        val e34 = ema(closes, 34)
        val slope = e21.last() - e21[(e21.lastIndex - 4).coerceAtLeast(0)]
        val touched = bars.takeLast(5).any { it.low <= e21.last() + atr * 0.30 && it.high >= e21.last() - atr * 0.30 }
        val up = e9.last() > e21.last() && e21.last() > e34.last() &&
            slope > atr * 0.025 && touched && c.close > e9.last() && c.close > c.open &&
            closePosition(c) >= 0.64 && bodyRatio(c) >= 0.25
        val down = e9.last() < e21.last() && e21.last() < e34.last() &&
            slope < -atr * 0.025 && touched && c.close < e9.last() && c.close < c.open &&
            closePosition(c) <= 0.36 && bodyRatio(c) >= 0.25
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "EMA Ribbon Pullback", "TREND_STRUCTURE",
            "ترتيب EMA9/21/34 مع إعادة اختبار EMA21 ثم إغلاق استئنافي.", quality(bodyRatio(c), directionalClose(c, direction), abs(slope) / atr))
    }

    private fun macdZeroLineContinuation(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val closes = bars.map { it.close }
        val macdLine = ema(closes, 12).last() - ema(closes, 26).last()
        val macdSeries = ema(closes, 12).zip(ema(closes, 26)).map { it.first - it.second }
        val signal = ema(macdSeries, 9)
        val hist = macdSeries.last() - signal.last()
        val priorHist = macdSeries[macdSeries.lastIndex - 1] - signal[signal.lastIndex - 1]
        val e21 = ema(closes, 21).last()
        val up = macdLine > 0.0 && hist > 0.0 && hist > priorHist &&
            c.close > e21 && c.close > c.open && directionalClose(c, "UP") >= 0.62
        val down = macdLine < 0.0 && hist < 0.0 && hist < priorHist &&
            c.close < e21 && c.close < c.open && directionalClose(c, "DOWN") >= 0.62
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "MACD Zero-Line Continuation", "TREND_MOMENTUM",
            "MACD على جهة الصفر الصحيحة مع تحسن المدرج السعري وإغلاق متوافق.", quality(abs(hist) / atr, abs(hist - priorHist) / atr, directionalClose(c, direction)))
    }

    private fun dmiDirectionalDrive(bars: List<VisualCandle>, c: VisualCandle, d: Dmi): Vote? {
        if (d.adx < 22.0 || abs(d.plus - d.minus) < 8.0) return null
        val direction = if (d.plus > d.minus) "UP" else "DOWN"
        val confirmed = if (direction == "UP") c.close > c.open && closePosition(c) >= 0.62
            else c.close < c.open && closePosition(c) <= 0.38
        if (!confirmed) return null
        return vote(direction, "DMI/ADX Directional Drive", "TREND_STRENGTH",
            "تفوق DI في اتجاه الصفقة مع ADX أعلى من حد الاتجاه وإغلاق M1 مؤيد.", quality(d.adx / 40.0, abs(d.plus - d.minus) / 30.0, directionalClose(c, direction)))
    }

    private fun superTrendContinuation(bars: List<VisualCandle>, c: VisualCandle): Vote? {
        val st = superTrend(bars)
        if (st == null) return null
        val e20 = ema(bars.map { it.close }, 20).last()
        val direction = st.direction
        val valid = if (direction == "UP") c.close > st.line && c.close > e20 && c.close > c.open
            else c.close < st.line && c.close < e20 && c.close < c.open
        if (!valid) return null
        return vote(direction, "ATR SuperTrend Continuation", "TREND_VOLATILITY",
            "اتجاه خط SuperTrend المبني على ATR مستمر والسعر يحافظ على جهته مع EMA20.", quality(abs(c.close - st.line) / atr(bars, 14), bodyRatio(c), directionalClose(c, direction)))
    }

    private fun rocAcceleration(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val closes = bars.map { it.close }
        if (closes.size < 12) return null
        val roc3 = closes.last() - closes[closes.lastIndex - 3]
        val priorRoc3 = closes[closes.lastIndex - 1] - closes[closes.lastIndex - 4]
        val roc8 = closes.last() - closes[closes.lastIndex - 8]
        val up = roc3 > 0.0 && roc8 > 0.0 && roc3 > priorRoc3 && c.close > c.open &&
            c.close > bars.last().close && closePosition(c) >= 0.62
        val down = roc3 < 0.0 && roc8 < 0.0 && roc3 < priorRoc3 && c.close < c.open &&
            c.close < bars.last().close && closePosition(c) <= 0.38
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "ROC Acceleration Continuation", "TREND_MOMENTUM",
            "تسارع معدل التغير القصير مع اتجاه 8 شموع وتأكيد جسم الشمعة.", quality(abs(roc3) / atr, abs(roc3 - priorRoc3) / atr, directionalClose(c, direction)))
    }

    private fun donchianBreakout(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val window = bars.takeLast(20)
        val high = window.maxOf { it.high }
        val low = window.minOf { it.low }
        val up = c.close > high + atr * 0.04 && c.close > c.open &&
            bodyRatio(c) >= 0.30 && closePosition(c) >= 0.68
        val down = c.close < low - atr * 0.04 && c.close < c.open &&
            bodyRatio(c) >= 0.30 && closePosition(c) <= 0.32
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        val distance = if (up) (c.close - high) / atr else (low - c.close) / atr
        return vote(direction, "Donchian 20 Breakout", "BREAKOUT_STRUCTURE",
            "إغلاق خارج أعلى/أدنى نطاق العشرين شمعة مع جسم سعري واضح.", quality(distance, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun bollingerSqueezeBreakout(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val closes = bars.map { it.close }
        val widths = (20..closes.size).mapNotNull { end -> bollinger(closes.subList(0, end), 20)?.width }
        if (widths.size < 8) return null
        val squeeze = widths.takeLast(8).minOrNull() ?: return null
        val recentWidth = widths.last()
        if (recentWidth > squeeze * 1.18) return null
        val band = bollinger(closes, 20) ?: return null
        val up = c.close > band.upper && c.close > c.open && closePosition(c) >= 0.70 && bodyRatio(c) >= 0.30
        val down = c.close < band.lower && c.close < c.open && closePosition(c) <= 0.30 && bodyRatio(c) >= 0.30
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "Bollinger Squeeze Breakout", "VOLATILITY_EXPANSION",
            "انضغاط عرض بولنجر في التاريخ ثم إغلاق حالي خارج الحد المقابل.", quality((recentWidth / squeeze).coerceAtMost(2.0) - 1.0, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun keltnerExpansionBreakout(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val closes = bars.map { it.close }
        val mid = ema(closes, 20).last()
        val upper = mid + atr * 1.5
        val lower = mid - atr * 1.5
        val prior = bars.last().close
        val up = prior <= upper && c.close > upper && c.close > c.open && closePosition(c) >= 0.68
        val down = prior >= lower && c.close < lower && c.close < c.open && closePosition(c) <= 0.32
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "Keltner Channel Expansion", "VOLATILITY_EXPANSION",
            "انتقال السعر من داخل قناة Keltner إلى خارجها مع توسع شمعة الاختراق.", quality(abs(c.close - mid) / atr / 1.5, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun atrExpansionBreakout(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val window = bars.takeLast(12)
        val high = window.maxOf { it.high }
        val low = window.minOf { it.low }
        val priorRangeMean = window.takeLast(10).map { it.high - it.low }.average()
        val expansion = (c.high - c.low) / atr
        if (priorRangeMean <= 0.0 || c.high - c.low < priorRangeMean * 1.35 || expansion < 1.10) return null
        val up = c.close > high && c.close > c.open && closePosition(c) >= 0.70
        val down = c.close < low && c.close < c.open && closePosition(c) <= 0.30
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "ATR Expansion Breakout", "VOLATILITY_EXPANSION",
            "مدى الشمعة أكبر بوضوح من متوسطه مع إغلاق خارج نطاق التماسك السابق.", quality(expansion / 2.0, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun narrowRangeSevenBreakout(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        if (bars.size < 8) return null
        val seven = bars.takeLast(7)
        val narrow = seven.last()
        if ((narrow.high - narrow.low) > seven.minOf { it.high - it.low } * 1.03) return null
        val up = c.close > narrow.high + atr * 0.03 && c.close > c.open && closePosition(c) >= 0.65
        val down = c.close < narrow.low - atr * 0.03 && c.close < c.open && closePosition(c) <= 0.35
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "NR7 Range Expansion", "BREAKOUT_STRUCTURE",
            "شمعة ضيقة ضمن أدنى مدى لسبع شموع أعقبها كسر مؤكد لنطاقها.", quality((seven.map { it.high - it.low }.average() / (narrow.high - narrow.low).coerceAtLeast(1e-9)), bodyRatio(c), directionalClose(c, direction)))
    }

    private fun bollingerReentry(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val band = bollinger(bars.map { it.close }, 20) ?: return null
        val up = c.low <= band.lower + atr * 0.18 && c.close > band.lower &&
            c.close > c.open && closePosition(c) >= 0.62
        val down = c.high >= band.upper - atr * 0.18 && c.close < band.upper &&
            c.close < c.open && closePosition(c) <= 0.38
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "Bollinger Band Re-entry", "MEAN_REVERSION",
            "رفض الحد الخارجي لبولينجر والعودة إلى داخل النطاق بإغلاق في اتجاه الارتداد.", quality(abs(c.close - band.middle) / atr, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun rsiTwoReversal(bars: List<VisualCandle>, c: VisualCandle): Vote? {
        val values = (bars.map { it.close } + c.close)
        val current = rsi(values, 2)
        val prior = rsi(bars.map { it.close }, 2)
        if (current == null || prior == null) return null
        val up = prior <= 8.0 && current > prior && c.close > c.open && c.close > bars.last().high
        val down = prior >= 92.0 && current < prior && c.close < c.open && c.close < bars.last().low
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "RSI-2 Mean Reversion", "OSCILLATOR_EXTREME",
            "عودة RSI(2) من تطرف حاد مع كسر بنية الشمعة السابقة في اتجاه الارتداد.", quality(abs(current - prior) / 35.0, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun williamsReversal(bars: List<VisualCandle>, c: VisualCandle): Vote? {
        val all = bars + c
        val prior = williamsR(bars, 14) ?: return null
        val current = williamsR(all, 14) ?: return null
        val up = prior <= -85.0 && current > -80.0 && c.close > c.open
        val down = prior >= -15.0 && current < -20.0 && c.close < c.open
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "Williams %R Reversal", "OSCILLATOR_EXTREME",
            "خروج Williams %R من منطقة التشبع مع شمعة انعكاس متوافقة.", quality(abs(current - prior) / 45.0, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun cciReentry(bars: List<VisualCandle>, c: VisualCandle): Vote? {
        val prior = cci(bars, 20) ?: return null
        val current = cci(bars + c, 20) ?: return null
        val up = prior < -100.0 && current >= -100.0 && c.close > c.open
        val down = prior > 100.0 && current <= 100.0 && c.close < c.open
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "CCI ±100 Re-entry", "OSCILLATOR_EXTREME",
            "عودة CCI إلى داخل نطاق ±100 بعد تطرف مع تأكيد اتجاه الشمعة.", quality(abs(current - prior) / 140.0, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun stochasticReversal(bars: List<VisualCandle>, c: VisualCandle): Vote? {
        val all = bars + c
        val kNow = stochasticK(all, 14) ?: return null
        val kPrior = stochasticK(bars, 14) ?: return null
        val dNow = averageLastK(all, 14, 3) ?: return null
        val dPrior = averageLastK(bars, 14, 3) ?: return null
        val up = kPrior <= dPrior && kNow > dNow && kNow <= 35.0 && c.close > c.open
        val down = kPrior >= dPrior && kNow < dNow && kNow >= 65.0 && c.close < c.open
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "Stochastic 14-3 Reversal", "OSCILLATOR_EXTREME",
            "تقاطع %K و%D عند منطقة متطرفة مع شمعة تؤكد الانعكاس.", quality(abs(kNow - dNow) / 25.0, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun rollingPivotRejection(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val window = bars.takeLast(20)
        val high = window.maxOf { it.high }
        val low = window.minOf { it.low }
        val close = window.last().close
        val pivot = (high + low + close) / 3.0
        val support = 2.0 * pivot - high
        val resistance = 2.0 * pivot - low
        val up = c.low <= support + atr * 0.20 && c.close > support && c.close > c.open
        val down = c.high >= resistance - atr * 0.20 && c.close < resistance && c.close < c.open
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "Rolling Pivot Rejection", "PRICE_LEVEL_REVERSAL",
            "رفض مستوى دعم/مقاومة محوري محسوب من نطاق السعر السابق.", quality(abs(c.close - if (up) support else resistance) / atr, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun swingPinbarRejection(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val window = bars.takeLast(20)
        val swingLow = window.minOf { it.low }
        val swingHigh = window.maxOf { it.high }
        val range = (c.high - c.low).coerceAtLeast(1e-9)
        val body = abs(c.close - c.open).coerceAtLeast(range * 0.04)
        val lowerWick = min(c.open, c.close) - c.low
        val upperWick = c.high - max(c.open, c.close)
        val up = c.low <= swingLow + atr * 0.24 && lowerWick >= body * 1.8 &&
            closePosition(c) >= 0.68 && c.close > c.open
        val down = c.high >= swingHigh - atr * 0.24 && upperWick >= body * 1.8 &&
            closePosition(c) <= 0.32 && c.close < c.open
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "Swing Pin-Bar Rejection", "CANDLE_REVERSAL",
            "ذيل رفض واضح عند قاع/قمة مرجعية مع إغلاق بعيد عن الطرف المرفوض.", quality((if (up) lowerWick else upperWick) / body, directionalClose(c, direction), bodyRatio(c)))
    }

    private fun threeCandleReversal(bars: List<VisualCandle>, c: VisualCandle): Vote? {
        if (bars.size < 2) return null
        val first = bars[bars.lastIndex - 1]
        val middle = bars.last()
        val firstBody = bodyRatio(first)
        val middleBody = bodyRatio(middle)
        val up = first.close < first.open && firstBody >= 0.45 &&
            middleBody <= 0.38 && c.close > c.open &&
            c.close >= (first.open + first.close) / 2.0
        val down = first.close > first.open && firstBody >= 0.45 &&
            middleBody <= 0.38 && c.close < c.open &&
            c.close <= (first.open + first.close) / 2.0
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "Three-Candle Star Reversal", "CANDLE_REVERSAL",
            "نمط ثلاثي: شمعة دفع، تباطؤ/نجمة، ثم شمعة انعكاس تتجاوز منتصف الجسم الأول.", quality(firstBody, bodyRatio(c), directionalClose(c, direction)))
    }

    private fun doubleTopBottomBreak(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val window = bars.takeLast(34)
        if (window.size < 24) return null
        val lows = window.indices.filter { i ->
            i in 1 until window.lastIndex && window[i].low <= window[i - 1].low &&
                window[i].low <= window[i + 1].low
        }
        val highs = window.indices.filter { i ->
            i in 1 until window.lastIndex && window[i].high >= window[i - 1].high &&
                window[i].high >= window[i + 1].high
        }
        var up = false
        var down = false
        if (lows.size >= 2) {
            val a = lows[lows.lastIndex - 1]
            val b = lows.last()
            if (b - a >= 4 && abs(window[a].low - window[b].low) <= atr * 0.30) {
                val neckline = (a..b).maxOf { window[it].high }
                up = c.close > neckline && c.close > c.open && closePosition(c) >= 0.65
            }
        }
        if (highs.size >= 2) {
            val a = highs[highs.lastIndex - 1]
            val b = highs.last()
            if (b - a >= 4 && abs(window[a].high - window[b].high) <= atr * 0.30) {
                val neckline = (a..b).minOf { window[it].low }
                down = c.close < neckline && c.close < c.open && closePosition(c) <= 0.35
            }
        }
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "Double Top/Bottom Neckline", "SWING_STRUCTURE",
            "قمتان/قاعان متقاربان نسبياً ثم كسر خط العنق بإغلاق مؤكد.", quality(bodyRatio(c), directionalClose(c, direction), 0.75))
    }

    private fun liquiditySweepReversal(bars: List<VisualCandle>, c: VisualCandle, atr: Double): Vote? {
        val window = bars.takeLast(12)
        val low = window.minOf { it.low }
        val high = window.maxOf { it.high }
        val range = (c.high - c.low).coerceAtLeast(1e-9)
        val lowerWick = min(c.open, c.close) - c.low
        val upperWick = c.high - max(c.open, c.close)
        val up = c.low < low - atr * 0.04 && c.close > low &&
            lowerWick / range >= 0.34 && closePosition(c) >= 0.66 && c.close > c.open
        val down = c.high > high + atr * 0.04 && c.close < high &&
            upperWick / range >= 0.34 && closePosition(c) <= 0.34 && c.close < c.open
        if (!up && !down) return null
        val direction = if (up) "UP" else "DOWN"
        return vote(direction, "Liquidity Sweep Reversal", "LIQUIDITY_STRUCTURE",
            "تجاوز قمة/قاع سابق ثم إغلاق عائد داخل النطاق، بما يوافق فرضية سحب السيولة.", quality((if (up) lowerWick else upperWick) / range, directionalClose(c, direction), bodyRatio(c)))
    }

    private fun vote(direction: String, name: String, group: String, reason: String, q: Double): Vote =
        Vote(direction, (74.0 + q.coerceIn(0.0, 1.0) * 22.0).roundToInt().coerceIn(76, 96),
            name, reason, group, "ACTIVE")

    private fun quality(a: Double, b: Double, c: Double): Double =
        (0.36 * a.coerceIn(0.0, 1.0) + 0.34 * b.coerceIn(0.0, 1.0) + 0.30 * c.coerceIn(0.0, 1.0))

    private fun dmi(bars: List<VisualCandle>, period: Int): Dmi {
        val start = (bars.lastIndex - period + 1).coerceAtLeast(1)
        var tr = 0.0
        var plus = 0.0
        var minus = 0.0
        for (i in start..bars.lastIndex) {
            val now = bars[i]
            val prev = bars[i - 1]
            tr += max(now.high - now.low, max(abs(now.high - prev.close), abs(now.low - prev.close)))
            val up = now.high - prev.high
            val down = prev.low - now.low
            if (up > down && up > 0.0) plus += up
            if (down > up && down > 0.0) minus += down
        }
        val p = if (tr > 0.0) 100.0 * plus / tr else 0.0
        val m = if (tr > 0.0) 100.0 * minus / tr else 0.0
        val sum = p + m
        val adx = if (sum > 0.0) 100.0 * abs(p - m) / sum else 0.0
        return Dmi(p, m, adx)
    }

    private fun superTrend(bars: List<VisualCandle>): SuperTrend? {
        if (bars.size < 15) return null
        val finalUpper = MutableList(bars.size) { 0.0 }
        val finalLower = MutableList(bars.size) { 0.0 }
        var direction = if (bars[1].close >= (bars[1].high + bars[1].low) / 2.0) "UP" else "DOWN"

        for (i in 1 until bars.size) {
            val atrValue = atr(bars.take(i + 1), 10)
            if (atrValue <= 0.0) return null
            val midpoint = (bars[i].high + bars[i].low) / 2.0
            val basicUpper = midpoint + 2.0 * atrValue
            val basicLower = midpoint - 2.0 * atrValue

            if (i == 1) {
                finalUpper[i] = basicUpper
                finalLower[i] = basicLower
            } else {
                val previousClose = bars[i - 1].close
                finalUpper[i] = if (basicUpper < finalUpper[i - 1] || previousClose > finalUpper[i - 1]) {
                    basicUpper
                } else finalUpper[i - 1]
                finalLower[i] = if (basicLower > finalLower[i - 1] || previousClose < finalLower[i - 1]) {
                    basicLower
                } else finalLower[i - 1]

                direction = if (direction == "UP") {
                    if (bars[i].close < finalLower[i]) "DOWN" else "UP"
                } else {
                    if (bars[i].close > finalUpper[i]) "UP" else "DOWN"
                }
            }
        }
        val line = if (direction == "UP") finalLower.last() else finalUpper.last()
        return SuperTrend(line, direction)
    }

    private fun bollinger(values: List<Double>, period: Int): Bands? {
        if (values.size < period) return null
        val sample = values.takeLast(period)
        val middle = sample.average()
        val variance = sample.sumOf { (it - middle) * (it - middle) } / period
        val deviation = sqrt(variance.coerceAtLeast(0.0))
        val upper = middle + 2.0 * deviation
        val lower = middle - 2.0 * deviation
        return Bands(upper, middle, lower, (upper - lower) / middle.coerceAtLeast(1e-9))
    }

    private fun cci(bars: List<VisualCandle>, period: Int): Double? {
        if (bars.size < period) return null
        val t = bars.takeLast(period).map { (it.high + it.low + it.close) / 3.0 }
        val mean = t.average()
        val deviation = t.map { abs(it - mean) }.average()
        return if (deviation <= 1e-12) 0.0 else (t.last() - mean) / (0.015 * deviation)
    }

    private fun williamsR(bars: List<VisualCandle>, period: Int): Double? {
        if (bars.size < period) return null
        val w = bars.takeLast(period)
        val high = w.maxOf { it.high }
        val low = w.minOf { it.low }
        return if (high <= low) null else -100.0 * (high - w.last().close) / (high - low)
    }

    private fun stochasticK(bars: List<VisualCandle>, period: Int): Double? {
        if (bars.size < period) return null
        val w = bars.takeLast(period)
        val high = w.maxOf { it.high }
        val low = w.minOf { it.low }
        return if (high <= low) null else 100.0 * (w.last().close - low) / (high - low)
    }

    private fun averageLastK(bars: List<VisualCandle>, period: Int, count: Int): Double? {
        if (bars.size < period + count - 1) return null
        val values = (0 until count).mapNotNull { offset ->
            val end = bars.size - offset
            stochasticK(bars.take(end), period)
        }
        return values.average().takeIf { it.isFinite() }
    }

    private fun rsi(values: List<Double>, period: Int): Double? {
        if (values.size <= period) return null
        val changes = (1 until values.size).map { values[it] - values[it - 1] }
        val recent = changes.takeLast(period)
        val gain = recent.sumOf { max(0.0, it) } / period
        val loss = recent.sumOf { max(0.0, -it) } / period
        return when {
            gain <= 1e-12 && loss <= 1e-12 -> 50.0
            loss <= 1e-12 -> 100.0
            gain <= 1e-12 -> 0.0
            else -> 100.0 - 100.0 / (1.0 + gain / loss)
        }
    }

    private fun atr(bars: List<VisualCandle>, period: Int): Double {
        if (bars.size < 2) return 0.0
        val start = (bars.lastIndex - period + 1).coerceAtLeast(1)
        return (start..bars.lastIndex).map { i ->
            max(bars[i].high - bars[i].low,
                max(abs(bars[i].high - bars[i - 1].close), abs(bars[i].low - bars[i - 1].close)))
        }.average().takeIf { it.isFinite() } ?: 0.0
    }

    private fun efficiency(values: List<Double>, period: Int): Double {
        if (values.size < 3) return 0.0
        val start = (values.lastIndex - period).coerceAtLeast(0)
        val path = (start + 1..values.lastIndex).sumOf { abs(values[it] - values[it - 1]) }
        return if (path <= 1e-12) 0.0 else abs(values.last() - values[start]) / path
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val output = ArrayList<Double>(values.size)
        var value = values.first()
        output.add(value)
        for (i in 1 until values.size) {
            value = values[i] * alpha + value * (1.0 - alpha)
            output.add(value)
        }
        return output
    }

    private fun bodyRatio(c: VisualCandle): Double =
        abs(c.close - c.open) / (c.high - c.low).coerceAtLeast(1e-9)

    private fun closePosition(c: VisualCandle): Double =
        ((c.close - c.low) / (c.high - c.low).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)

    private fun directionalClose(c: VisualCandle, direction: String): Double =
        if (direction == "UP") closePosition(c) else 1.0 - closePosition(c)

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)
}