package com.quotexauto.omega

import android.content.Context
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class TrioStrategyEngine(
    val id: String,
    val title: String,
    val description: String
) {
    ALLIGATOR(
        "ALLIGATOR",
        "Alligator",
        "Bill Williams Alligator: SMMA 13/8/5 مع AO وRSI وتصحيح ثم استئناف. لا يعتمد على MACD أو Supertrend."
    ),
    MACD_HISTOGRAM(
        "MACD_HISTOGRAM",
        "MACD Histogram",
        "MACD 12/26/9: اتجاه خط الصفر وتحوّل زخم Histogram بعد انكماش أو عبور، مع تحقق شمعة الدخول."
    ),
    SUPERTREND(
        "SUPERTREND",
        "Supertrend",
        "Supertrend ATR(10) × 2.8: اتجاه ثابت، إعادة اختبار فعلية للخط، ثم استئناف السعر. لا يعتمد على MACD أو Alligator."
    );

    companion object {
        fun fromId(id: String?): TrioStrategyEngine =
            values().firstOrNull { it.id == id } ?: ALLIGATOR
    }
}

/** App-local preference; this app has its own applicationId and does not share state with Q-ENGINE. */
object TrioStrategySelectionStore {
    private const val PREFS = "trio_independent_strategy_selection"
    private const val KEY_SELECTED = "selected_engine"

    fun selected(context: Context): TrioStrategyEngine {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED, TrioStrategyEngine.ALLIGATOR.id)
        return TrioStrategyEngine.fromId(raw)
    }

    fun select(context: Context, engine: TrioStrategyEngine) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED, engine.id)
            .apply()
    }
}

/**
 * Dispatches to exactly one user-selected engine. No voting, score blending,
 * confirmation from another strategy, or automatic engine substitution occurs.
 */
object TrioStrategyRouter {
    const val REQUIRED_CANDLES = 50
    const val MAX_HISTORY_CANDLES = 100
    const val MIN_FINAL_SCORE = 75

    fun waitDecision(
        reason: String,
        candleCount: Int = 0,
        engine: TrioStrategyEngine = TrioStrategyEngine.ALLIGATOR,
        details: String = ""
    ): IndicatorDecision = IndicatorDecision(
        signal = "SCAN",
        rsi = null,
        emaTrend = "غير مستخدم كمصوّت",
        macdTrend = "غير محسوم",
        reason = reason,
        closedCandles = candleCount,
        directionBias = "محايد — لا توجد إشارة مكتملة",
        strengthScore = 0,
        instantTrend = "بانتظار شروط " + engine.title,
        overallTrend = "محرك مستقل: " + engine.title,
        strategyName = engine.title,
        marketRegime = "بانتظار إعداد " + engine.title,
        strategyConsensus = details.ifBlank {
            "المحرك المحدد: " + engine.title + " فقط؛ لا تصويت أو دمج مع المحركين الآخرين."
        }
    )

    fun evaluate(
        engine: TrioStrategyEngine,
        closedCandles: List<VisualCandle>,
        formingCandle: VisualCandle?,
        diagnosticBase: IndicatorDecision
    ): IndicatorDecision {
        val closed = closedCandles.takeLast(MAX_HISTORY_CANDLES)
        if (closed.size < REQUIRED_CANDLES) {
            return waitDecision(
                "بيانات M1 غير كافية: ${closed.size}/$REQUIRED_CANDLES شمعة مغلقة.",
                closed.size,
                engine
            )
        }
        if (closed.any { !valid(it) } ||
            closed.zipWithNext().any { it.first.x >= it.second.x }
        ) {
            return waitDecision("تم رفض بيانات OHLC غير صالحة أو غير مرتبة.", closed.size, engine)
        }
        val trigger = formingCandle ?: return waitDecision(
            "الشمعة الجارية غير متاحة؛ لا تُصدر الاستراتيجية إشارة من الشموع المغلقة وحدها.",
            closed.size,
            engine
        )
        if (!valid(trigger) || trigger.x <= closed.last().x) {
            return waitDecision("الشمعة الجارية غير صالحة أو لا تتبع آخر شمعة مغلقة.", closed.size, engine)
        }

        val base = diagnosticBase.copy(closedCandles = closed.size)
        return when (engine) {
            TrioStrategyEngine.ALLIGATOR -> {
                val result = M1AlligatorStrategy.evaluate(
                    visibleClosedCandles = closed,
                    diagnosticBase = base,
                    formingCandle = trigger,
                    minimumScore = 65
                )
                result.copy(
                    strategyName = TrioStrategyEngine.ALLIGATOR.title,
                    strategyConsensus = "Alligator مستقل بالكامل؛ لم تُستخدم MACD Histogram أو Supertrend."
                )
            }
            TrioStrategyEngine.MACD_HISTOGRAM ->
                MacdHistogramIndependentStrategy.evaluate(closed, trigger, base)
            TrioStrategyEngine.SUPERTREND ->
                SupertrendIndependentStrategy.evaluate(closed, trigger, base)
        }
    }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)
}

/** A stand-alone MACD 12/26/9 histogram strategy. */
object MacdHistogramIndependentStrategy {
    const val NAME = "MACD Histogram"
    private const val MIN_BARS = 50
    private const val FAST = 12
    private const val SLOW = 26
    private const val SIGNAL = 9

    fun evaluate(
        closed: List<VisualCandle>,
        trigger: VisualCandle?,
        base: IndicatorDecision,
        minimumScore: Int = 75
    ): IndicatorDecision {
        val count = closed.size
        if (count < MIN_BARS) return wait(base, count, "يلزم $MIN_BARS شمعة M1 مغلقة لتهيئة MACD Histogram.")
        if (closed.any { !valid(it) } || closed.zipWithNext().any { it.first.x >= it.second.x }) {
            return wait(base, count, "بيانات MACD غير صالحة أو غير مرتبة.")
        }
        val forming = trigger ?: return wait(base, count, "بانتظار شمعة التفعيل الجارية.")
        if (!valid(forming) || forming.x <= closed.last().x) {
            return wait(base, count, "شمعة MACD الجارية غير صالحة أو غير متزامنة.")
        }

        val closes = closed.map { it.close }
        val emaFast = ema(closes, FAST)
        val emaSlow = ema(closes, SLOW)
        val macdLine = closes.indices.map { emaFast[it] - emaSlow[it] }
        val signalLine = ema(macdLine, SIGNAL)
        val histogram = macdLine.indices.map { macdLine[it] - signalLine[it] }
        val last = closed.last()
        val atr = atr(closed, 14)
        if (!atr.isFinite() || atr <= 1e-8) return wait(base, count, "تعذر حساب ATR لتطبيع MACD.")

        val h0 = histogram.last()
        val h1 = histogram[histogram.lastIndex - 1]
        val h2 = histogram[histogram.lastIndex - 2]
        val line = macdLine.last()
        val signal = signalLine.last()
        val recentCrossUp = (histogram.lastIndex - 3 until histogram.lastIndex).any { i ->
            histogram[i] <= 0.0 && histogram[i + 1] > 0.0
        }
        val recentCrossDown = (histogram.lastIndex - 3 until histogram.lastIndex).any { i ->
            histogram[i] >= 0.0 && histogram[i + 1] < 0.0
        }
        val bullishMomentum = h0 > 0.0 && line > 0.0 && line > signal &&
            (h0 > h1 && h1 >= h2 || recentCrossUp)
        val bearishMomentum = h0 < 0.0 && line < 0.0 && line < signal &&
            (h0 < h1 && h1 <= h2 || recentCrossDown)
        val direction = when {
            bullishMomentum -> "UP"
            bearishMomentum -> "DOWN"
            else -> null
        }
        if (direction == null) {
            return wait(
                base, count,
                "MACD Histogram لم يثبت بعد توافق خط الصفر مع تسارع الزخم بعد الانكماش.",
                line, signal, h0
            )
        }

        val sign = if (direction == "UP") 1.0 else -1.0
        val body = bodyRatio(forming)
        val closePosition = closePosition(forming)
        val directionalClose = if (sign > 0) closePosition else 1.0 - closePosition
        val rangeAtr = (forming.high - forming.low) / atr
        val progressAtr = sign * (forming.close - last.close) / atr
        val extensionAtr = sign * (forming.close - emaSlow.last()) / atr
        val momentumSlopeAtr = sign * (h0 - h2) / atr

        if (body < 0.12 || directionalClose < 0.56 || rangeAtr !in 0.10..2.60 ||
            progressAtr < 0.015 || momentumSlopeAtr <= 0.0
        ) {
            return wait(
                base, count,
                "اتجاه MACD موجود، لكن شمعة التفعيل أو استمرار Histogram لم يكتمل.",
                line, signal, h0
            )
        }
        if (extensionAtr > 1.85) {
            return wait(base, count, "MACD Histogram حجب الدخول المتأخر: السعر ممتد عن EMA26.", line, signal, h0)
        }

        val lastSeven = closed.takeLast(7)
        val trailingRun = trailingBars(lastSeven, sign)
        val hasPullback = lastSeven.dropLast(1).any {
            sign * (it.close - it.open) <= -atr * 0.10
        }
        val moveAtr = sign * (last.close - closed[closed.lastIndex - 7].close) / atr
        if (trailingRun >= 4 && moveAtr >= 1.90 && !hasPullback) {
            return wait(base, count, "MACD Histogram حجب مطاردة موجة مكتملة دون تصحيح حديث.", line, signal, h0)
        }

        val slopeQuality = (momentumSlopeAtr / 0.12).coerceIn(0.0, 1.0)
        val bodyQuality = ((body - 0.12) / 0.45).coerceIn(0.0, 1.0)
        val closeQuality = ((directionalClose - 0.56) / 0.36).coerceIn(0.0, 1.0)
        val progressQuality = (progressAtr / 0.30).coerceIn(0.0, 1.0)
        val score = (75.0 + 7.0 * slopeQuality + 6.0 * bodyQuality +
            6.0 * closeQuality + 4.0 * progressQuality).roundToInt().coerceIn(75, 96)
        val localMinimum = minimumScore.coerceIn(60, 96)
        if (score < localMinimum) {
            return wait(
                base, count,
                "MACD Histogram: الجودة الفنية $score/100 أقل من الحد الشخصي المتكيف $localMinimum/100.",
                line, signal, h0
            )
        }

        return base.copy(
            signal = direction,
            rsi = null,
            emaTrend = if (sign > 0) "MACD line أعلى خط الصفر" else "MACD line أسفل خط الصفر",
            macdTrend = if (sign > 0) "Histogram موجب ومتسارع" else "Histogram سالب ومتسارع",
            macdLine = line,
            macdSignal = signal,
            macdHistogram = h0,
            reason = "إشارة $direction من MACD Histogram المستقل (12/26/9): خط الصفر والزخم متوافقان، وشمعة التفعيل تؤكد الحركة. الامتداد عن EMA26=${fmt(extensionAtr)} ATR؛ التقدم=${fmt(progressAtr)} ATR. الجودة الفنية $score/100 وليست احتمال نجاح.",
            closedCandles = count,
            directionBias = if (sign > 0) "صعود UP — MACD Histogram" else "هبوط DOWN — MACD Histogram",
            strengthScore = score,
            instantTrend = "زخم Histogram مستقل",
            overallTrend = if (sign > 0) "زخم صاعد" else "زخم هابط",
            strategyName = NAME,
            trendFeature = sign * 0.55,
            momentumFeature = sign * slopeQuality,
            priceActionFeature = sign * directionalClose,
            secondaryFeature = 0.0,
            marketRegime = "زخم سعري",
            strategyConsensus = "MACD Histogram وحده؛ لا يدخل Alligator ولا Supertrend في الحساب.",
            supportLevel = if (sign < 0) last.low else null,
            resistanceLevel = if (sign > 0) last.high else null,
            supportZoneLow = null,
            supportZoneHigh = null,
            resistanceZoneLow = null,
            resistanceZoneHigh = null,
            falseBreakout = null,
            volatilityRatio = rangeAtr,
            modelPrediction = null
        )
    }

    private fun wait(
        base: IndicatorDecision,
        count: Int,
        reason: String,
        line: Double? = null,
        signal: Double? = null,
        histogram: Double? = null
    ) = base.copy(
        signal = "SCAN",
        rsi = null,
        emaTrend = "MACD فقط",
        macdTrend = "بانتظار اكتمال Histogram",
        macdLine = line,
        macdSignal = signal,
        macdHistogram = histogram,
        reason = reason,
        closedCandles = count,
        directionBias = "محايد — MACD Histogram",
        strengthScore = 0,
        instantTrend = "بانتظار زخم MACD",
        overallTrend = "محرك MACD Histogram مستقل",
        strategyName = NAME,
        marketRegime = "زخم غير مكتمل",
        strategyConsensus = "MACD Histogram مستقل؛ لا تصويت أو تأكيد من أي محرك آخر.",
        modelPrediction = null
    )

    private fun trailingBars(bars: List<VisualCandle>, sign: Double): Int {
        var count = 0
        for (c in bars.asReversed()) {
            if (sign * (c.close - c.open) > 0.0) count++ else break
        }
        return count
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(values.size)
        var current = values.first()
        result.add(current)
        for (i in 1 until values.size) {
            current = values[i] * alpha + current * (1.0 - alpha)
            result.add(current)
        }
        return result
    }

    private fun atr(bars: List<VisualCandle>, period: Int): Double {
        val start = (bars.lastIndex - period + 1).coerceAtLeast(1)
        return (start..bars.lastIndex).map { i ->
            val c = bars[i]
            val previous = bars[i - 1].close
            max(c.high - c.low, max(abs(c.high - previous), abs(c.low - previous)))
        }.average()
    }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)

    private fun bodyRatio(c: VisualCandle): Double =
        abs(c.close - c.open) / (c.high - c.low).coerceAtLeast(1e-8)

    private fun closePosition(c: VisualCandle): Double =
        ((c.close - c.low) / (c.high - c.low).coerceAtLeast(1e-8)).coerceIn(0.0, 1.0)

    private fun fmt(value: Double): String = String.format(java.util.Locale.US, "%.3f", value)
}

data class SupertrendPoint(val line: Double, val bullish: Boolean, val atr: Double)

/** A stand-alone Supertrend ATR(10) x 2.8 trend-continuation strategy. */
object SupertrendIndependentStrategy {
    const val NAME = "Supertrend"
    private const val ATR_PERIOD = 10
    private const val MULTIPLIER = 2.8
    private const val MIN_BARS = 50
    private const val MAX_EXTENSION_ATR = 1.85

    fun calculateSeries(bars: List<VisualCandle>): List<SupertrendPoint> {
        if (bars.isEmpty()) return emptyList()
        val atrs = trueRangeAtrSeries(bars, ATR_PERIOD)
        val upper = MutableList(bars.size) { 0.0 }
        val lower = MutableList(bars.size) { 0.0 }
        val result = ArrayList<SupertrendPoint>(bars.size)
        var bullish = true
        for (i in bars.indices) {
            val mid = (bars[i].high + bars[i].low) / 2.0
            val basicUpper = mid + MULTIPLIER * atrs[i]
            val basicLower = mid - MULTIPLIER * atrs[i]
            if (i == 0) {
                upper[i] = basicUpper
                lower[i] = basicLower
            } else {
                upper[i] = if (basicUpper < upper[i - 1] || bars[i - 1].close > upper[i - 1]) {
                    basicUpper
                } else upper[i - 1]
                lower[i] = if (basicLower > lower[i - 1] || bars[i - 1].close < lower[i - 1]) {
                    basicLower
                } else lower[i - 1]

                if (bullish && bars[i].close < lower[i]) bullish = false
                else if (!bullish && bars[i].close > upper[i]) bullish = true
            }
            result += SupertrendPoint(
                line = if (bullish) lower[i] else upper[i],
                bullish = bullish,
                atr = atrs[i]
            )
        }
        return result
    }

    fun evaluate(
        closed: List<VisualCandle>,
        trigger: VisualCandle?,
        base: IndicatorDecision,
        minimumScore: Int = 75
    ): IndicatorDecision {
        val count = closed.size
        if (count < MIN_BARS) return wait(base, count, "يلزم $MIN_BARS شمعة M1 مغلقة لحساب Supertrend.")
        if (closed.any { !valid(it) } || closed.zipWithNext().any { it.first.x >= it.second.x }) {
            return wait(base, count, "بيانات Supertrend غير صالحة أو غير مرتبة.")
        }
        val forming = trigger ?: return wait(base, count, "Supertrend ينتظر شمعة التفعيل الجارية.")
        if (!valid(forming) || forming.x <= closed.last().x) {
            return wait(base, count, "شمعة Supertrend الجارية غير صالحة أو غير متزامنة.")
        }

        val series = calculateSeries(closed)
        val now = series.last()
        val previous = series[series.lastIndex - 1]
        val last = closed.last()
        val atr = now.atr
        if (atr <= 1e-8 || now.bullish != previous.bullish) {
            return wait(base, count, "Supertrend لم يثبت اتجاهه بعد.", now)
        }
        val sign = if (now.bullish) 1.0 else -1.0

        // Each historical bar is compared with its own contemporaneous trail.
        // A distant persistent trend is not mistaken for a fresh continuation.
        val start = (closed.lastIndex - 8).coerceAtLeast(0)
        val retestIndex = (start until closed.lastIndex).lastOrNull { i ->
            val point = series[i]
            val candle = closed[i]
            if (now.bullish) {
                point.bullish &&
                    candle.low <= point.line &&
                    candle.low >= point.line - point.atr * 0.55 &&
                    candle.close > point.line &&
                    candle.close > candle.open
            } else {
                !point.bullish &&
                    candle.high >= point.line &&
                    candle.high <= point.line + point.atr * 0.55 &&
                    candle.close < point.line &&
                    candle.close < candle.open
            }
        }
        if (retestIndex == null) {
            return wait(base, count, "اتجاه Supertrend قائم، لكن لا توجد ملامسة فعلية حديثة لخطه التاريخي ثم إغلاق مستعيد.", now)
        }
        val retestPoint = series[retestIndex]
        val retestCandle = closed[retestIndex]
        val retestDistanceAtr = abs(retestCandle.close - retestPoint.line) /
            retestPoint.atr.coerceAtLeast(1e-8)

        val closedResume = if (sign > 0) last.close > now.line && last.close >= last.open
            else last.close < now.line && last.close <= last.open
        if (!closedResume) return wait(base, count, "إعادة الاختبار ظهرت لكن آخر إغلاق لم يستأنف اتجاه Supertrend.", now)

        val body = bodyRatio(forming)
        val closePos = closePosition(forming)
        val directionalClose = if (sign > 0) closePos else 1.0 - closePos
        val triggerRangeAtr = (forming.high - forming.low) / atr
        val progressAtr = sign * (forming.close - last.close) / atr
        val ema20 = ema(closed.map { it.close }, 20).last()
        // Measure lateness from the adaptive market mean, not from the
        // Supertrend band itself (whose nominal ATR multiplier is 2.8).
        val extensionAtr = sign * (forming.close - ema20) / atr
        val confirming = if (sign > 0) {
            forming.close > forming.open && forming.close > last.close
        } else {
            forming.close < forming.open && forming.close < last.close
        }
        if (!confirming || body < 0.14 || directionalClose < 0.58 ||
            triggerRangeAtr !in 0.10..2.60 || progressAtr < 0.015
        ) {
            return wait(base, count, "Supertrend: شمعة التفعيل لا تؤكد الاستئناف بعد إعادة الاختبار.", now)
        }
        if (extensionAtr > MAX_EXTENSION_ATR) {
            return wait(base, count, "Supertrend حجب الدخول المتأخر بسبب ابتعاد السعر عن EMA20 أكثر من الحد.", now)
        }

        val bodyQuality = ((body - 0.14) / 0.45).coerceIn(0.0, 1.0)
        val closeQuality = ((directionalClose - 0.58) / 0.34).coerceIn(0.0, 1.0)
        val retestQuality = (1.0 - retestDistanceAtr / 0.75).coerceIn(0.0, 1.0)
        val progressQuality = (progressAtr / 0.30).coerceIn(0.0, 1.0)
        val extensionQuality = (1.0 - extensionAtr / MAX_EXTENSION_ATR).coerceIn(0.0, 1.0)
        val score = (75.0 + 5.0 * bodyQuality + 5.0 * closeQuality +
            6.0 * retestQuality + 5.0 * progressQuality + 4.0 * extensionQuality)
            .roundToInt().coerceIn(75, 96)
        val localMinimum = minimumScore.coerceIn(60, 96)
        if (score < localMinimum) {
            return wait(base, count,
                "Supertrend: الجودة الفنية $score/100 أقل من الحد الشخصي المتكيف $localMinimum/100.", now)
        }
        val direction = if (sign > 0) "UP" else "DOWN"
        return base.copy(
            signal = direction,
            rsi = null,
            emaTrend = "غير مستخدم — Supertrend فقط",
            macdTrend = "غير مستخدم — Supertrend فقط",
            macdLine = null,
            macdSignal = null,
            macdHistogram = null,
            reason = "إشارة $direction من Supertrend(10, 2.8) المستقل: الاتجاه ثابت، وإعادة اختبار تاريخية مؤكدة، ثم استئناف وإغلاق الشمعة الجارية في الاتجاه. الامتداد عن EMA20=${fmt(extensionAtr)} ATR؛ التقدم=${fmt(progressAtr)} ATR. الجودة الفنية $score/100 وليست احتمال نجاح.",
            closedCandles = count,
            directionBias = if (sign > 0) "صعود UP — Supertrend" else "هبوط DOWN — Supertrend",
            strengthScore = score,
            instantTrend = "إعادة اختبار واستئناف Supertrend",
            overallTrend = if (sign > 0) "اتجاه صاعد" else "اتجاه هابط",
            strategyName = NAME,
            trendFeature = sign * 0.75,
            momentumFeature = sign * progressQuality,
            priceActionFeature = sign * directionalClose,
            secondaryFeature = 0.0,
            marketRegime = "اتجاه واضح",
            strategyConsensus = "Supertrend وحده؛ لا يدخل Alligator أو MACD Histogram في الحساب.",
            supportLevel = if (sign > 0) now.line else last.low,
            resistanceLevel = if (sign < 0) now.line else last.high,
            volatilityRatio = triggerRangeAtr,
            falseBreakout = null,
            modelPrediction = null
        )
    }

    private fun wait(
        base: IndicatorDecision,
        count: Int,
        reason: String,
        point: SupertrendPoint? = null
    ) = base.copy(
        signal = "SCAN",
        rsi = null,
        emaTrend = "Supertrend مستقل",
        macdTrend = "غير مستخدم",
        macdLine = null,
        macdSignal = null,
        macdHistogram = null,
        reason = reason,
        closedCandles = count,
        directionBias = "محايد — Supertrend",
        strengthScore = 0,
        instantTrend = "بانتظار إعادة اختبار Supertrend",
        overallTrend = point?.let { if (it.bullish) "اتجاه صاعد" else "اتجاه هابط" } ?: "غير محسوم",
        strategyName = NAME,
        marketRegime = "إعداد Supertrend غير مكتمل",
        strategyConsensus = "Supertrend مستقل؛ لا تصويت أو تأكيد من أي محرك آخر.",
        supportLevel = point?.takeIf { it.bullish }?.line,
        resistanceLevel = point?.takeIf { !it.bullish }?.line,
        modelPrediction = null
    )

    private fun trueRangeAtrSeries(bars: List<VisualCandle>, period: Int): List<Double> {
        val trueRanges = bars.mapIndexed { i, c ->
            if (i == 0) c.high - c.low else {
                val previous = bars[i - 1].close
                max(c.high - c.low, max(abs(c.high - previous), abs(c.low - previous)))
            }
        }
        val result = MutableList(bars.size) { 0.0 }
        var atr = trueRanges.take(period.coerceAtMost(trueRanges.size)).average()
        for (i in bars.indices) {
            atr = if (i < period) {
                trueRanges.take(i + 1).average()
            } else {
                (atr * (period - 1) + trueRanges[i]) / period
            }
            result[i] = atr.coerceAtLeast(1e-8)
        }
        return result
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val alpha = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(values.size)
        var current = values.first()
        result.add(current)
        for (i in 1 until values.size) {
            current = values[i] * alpha + current * (1.0 - alpha)
            result.add(current)
        }
        return result
    }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)

    private fun bodyRatio(c: VisualCandle): Double =
        abs(c.close - c.open) / (c.high - c.low).coerceAtLeast(1e-8)

    private fun closePosition(c: VisualCandle): Double =
        ((c.close - c.low) / (c.high - c.low).coerceAtLeast(1e-8)).coerceIn(0.0, 1.0)

    private fun fmt(value: Double): String = String.format(java.util.Locale.US, "%.3f", value)
}
