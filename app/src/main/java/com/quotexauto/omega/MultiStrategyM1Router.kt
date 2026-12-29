package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Minimal live M1 engine.
 *
 * The only entry setups are:
 * 1) Trend pullback continuation, only when completed M4 bars show a trend.
 * 2) Failed breakout reversal, only after a completed M1 bar sweeps a recent
 *    20-bar boundary, closes back inside, and the next M1 candle confirms it.
 *
 * Screen-derived OHLC is approximate chart geometry, not broker-supplied data.
 */
object MultiStrategyM1Router {
    const val REQUIRED_CANDLES = 40
    const val MIN_FINAL_SCORE = 72
    const val ACTIVE_STRATEGY_COUNT = 2
    const val STRATEGY_NAME = "Professional M1 Two-Strategy Engine"

    const val TREND_PULLBACK_NAME = "M1 Trend Pullback Continuation"
    const val FALSE_BREAKOUT_NAME = "M1 False Breakout Reversal"

    val ACTIVE_STRATEGY_NAMES = listOf(TREND_PULLBACK_NAME, FALSE_BREAKOUT_NAME)

    private data class Candidate(
        val direction: String,
        val score: Int,
        val name: String,
        val reason: String,
        val falseBreakoutLabel: String? = null
    )

    fun waitDecision(
        reason: String,
        candleCount: Int = 0,
        regime: String = "بانتظار سياق M4",
        details: String = ""
    ): IndicatorDecision = IndicatorDecision(
        signal = "SCAN",
        rsi = null,
        emaTrend = "غير محسوم",
        macdTrend = "غير مستخدم",
        reason = reason,
        closedCandles = candleCount,
        directionBias = "محايد — لا توجد إشارة",
        strengthScore = 0,
        instantTrend = "انتظار إعداد M1 مكتمل",
        overallTrend = regime,
        strategyName = STRATEGY_NAME,
        marketRegime = regime,
        strategyConsensus = (details.ifBlank { "استراتيجيتان فقط: اتجاه بعد تصحيح، واختراق كاذب مؤكد." }) +
            "\nالنشطتان: " + ACTIVE_STRATEGY_NAMES.joinToString(" • ")
    )

    fun evaluate(
        visibleClosedCandles: List<VisualCandle>,
        formingCandle: VisualCandle?,
        quotexNowMillis: Long,
        diagnosticBase: IndicatorDecision
    ): IndicatorDecision {
        val count = visibleClosedCandles.size
        if (count < REQUIRED_CANDLES) {
            return waitDecision(
                "يلزم " + REQUIRED_CANDLES + " شمعة M1 مغلقة على الأقل؛ المتاح " + count +
                    ". لا تُصدر الاستراتيجيتان إشارة من عينة أقصر.",
                count,
                "بيانات M1 غير مكتملة"
            )
        }

        val closed = visibleClosedCandles.takeLast(REQUIRED_CANDLES)
        if (closed.any { !valid(it) } ||
            closed.zipWithNext().any { it.first.x >= it.second.x } ||
            !hasConsistentHorizontalCadence(closed)
        ) {
            return waitDecision(
                "تم رفض بيانات OHLC أو تسلسل الشموع؛ لا يمكن بناء سياق زمني موثوق من الرسم الحالي.",
                count,
                "بيانات M1 مرفوضة"
            )
        }

        if (formingCandle == null) {
            return waitDecision(
                "لم تُكتشف شمعة M1 الجارية؛ لن نستبدلها بآخر شمعة مغلقة.",
                count,
                "شمعة الدخول غير متاحة"
            )
        }
        if (!valid(formingCandle) || formingCandle.x <= closed.last().x ||
            !hasConsistentFormingCandleSpacing(closed, formingCandle)
        ) {
            return waitDecision(
                "قراءة شمعة M1 الجارية غير صالحة أو غير متصلة بالشموع المغلقة.",
                count,
                "تسلسل الشموع غير متصل"
            )
        }

        val mappedM1 = mapClosedBarsToQuotexMinutes(closed, quotexNowMillis)
            ?: return waitDecision(
                "تعذّرت محاذاة الشموع المغلقة مع دقائق UTC أو اكتُشفت فجوة في الرسم.",
                count,
                "مزامنة M4 غير مكتملة"
            )
        val m4Bars = FourMinuteTrendEntryEngine.aggregateFourMinute(mappedM1)
        val context = FourMinuteTrendEntryEngine.analyzeContext(m4Bars)
            ?: return waitDecision(
                "لا تتوفر ثماني شموع M4 مكتملة لتحديد حالة السوق.",
                count,
                "سياق M4 غير مكتمل",
                "المطلوب 8 شموع M4 مكتملة؛ المتاح " + m4Bars.size + "."
            )

        if (context.regime == FourMinuteTrendEntryEngine.Regime.HIGH_VOLATILITY) {
            return waitDecision(
                "تم إيقاف الإشارات مؤقتًا بسبب توسع تذبذب غير اعتيادي في M4.",
                count,
                "M4: " + context.regime.label,
                "ATR ratio=" + format(context.volatilityRatio)
            )
        }

        val candidates = mutableListOf<Candidate>()
        val trendState: String

        if (context.regime == FourMinuteTrendEntryEngine.Regime.TREND &&
            (context.direction == "UP" || context.direction == "DOWN")
        ) {
            val vote = M1SequenceStructureAnalyzer.trendContinuation(
                history = closed,
                trigger = formingCandle,
                direction = context.direction!!
            )
            if (vote != null) {
                candidates += Candidate(
                    direction = vote.direction,
                    score = vote.score,
                    name = TREND_PULLBACK_NAME,
                    reason = vote.reason
                )
                trendState = vote.direction + " — اكتمل تصحيح EMA واستئناف الاتجاه"
            } else {
                trendState = "لا يوجد تصحيح واستئناف مكتمل"
            }
        } else {
            trendState = "غير مفعّلة؛ حالة M4=" + context.regime.label
        }

        val failedBreak = M1SequenceStructureAnalyzer.falseBreakoutFilter(closed)
        val falseBreakState: String
        if (failedBreak == null) {
            falseBreakState = "لا يوجد اختراق كاذب مكتمل على شمعة مغلقة"
        } else {
            val contextAllowsReversal = when (context.regime) {
                FourMinuteTrendEntryEngine.Regime.RANGE,
                FourMinuteTrendEntryEngine.Regime.TRANSITION -> true
                FourMinuteTrendEntryEngine.Regime.TREND ->
                    context.direction == failedBreak.direction
                else -> false
            }
            val triggerConfirmation = confirmFalseBreakout(
                history = closed,
                trigger = formingCandle,
                direction = failedBreak.direction
            )
            if (contextAllowsReversal && triggerConfirmation != null) {
                val m4AlignmentBonus = if (context.direction == failedBreak.direction) 2 else 0
                val score = (failedBreak.score * 0.78 +
                    triggerConfirmation * 0.22 + m4AlignmentBonus)
                    .roundToInt().coerceIn(0, 100)
                candidates += Candidate(
                    direction = failedBreak.direction,
                    score = score,
                    name = FALSE_BREAKOUT_NAME,
                    reason = failedBreak.reason +
                        "؛ أكدت شمعة M1 التالية الارتداد بإغلاق اتجاهي واضح.",
                    falseBreakoutLabel = failedBreak.label
                )
                falseBreakState = failedBreak.direction + " — اختراق فاشل وتأكيد لاحق"
            } else {
                falseBreakState = when {
                    !contextAllowsReversal ->
                        "مرفوض؛ انعكاس معاكس لسياق M4 أو غير ملائم لحالة السوق"
                    else -> "ظهر الاختراق الكاذب لكن شمعة التأكيد التالية لم تكتمل"
                }
            }
        }

        if (candidates.isEmpty()) {
            return waitDecision(
                "لم يكتمل أي من الإعدادين. لا توجد إشارة لمجرد حركة سعرية عادية؛ يستمر الفحص.",
                count,
                "M4: " + context.regime.label,
                "الاتجاه M4=" + (context.direction ?: "محايد") +
                    "؛ Trend Pullback=" + trendState +
                    "؛ False Breakout=" + falseBreakState +
                    "؛ الكفاءة=" + format(context.efficiency) +
                    "؛ ATR ratio=" + format(context.volatilityRatio)
            ).copy(
                emaTrend = context.direction ?: "محايد",
                overallTrend = "M4: " + context.regime.label,
                volatilityRatio = context.volatilityRatio
            )
        }

        val directions = candidates.map { it.direction }.distinct()
        if (directions.size > 1) {
            return waitDecision(
                "تم إيقاف الإشارة لأن الإعدادين أعطيا اتجاهين متعاكسين في اللقطة نفسها.",
                count,
                "تعارض إعدادين",
                candidates.joinToString(" | ") { it.name + "=" + it.direction }
            )
        }

        val selected = candidates.maxByOrNull { it.score }!!
        val confirmationBonus = if (candidates.size == 2) 2 else 0
        val score = (selected.score + confirmationBonus).coerceIn(0, 100)
        if (score < MIN_FINAL_SCORE) {
            return waitDecision(
                "الإعداد اكتمل لكن درجة جودته " + score + "/100 أقل من حد الإشارة " +
                    MIN_FINAL_SCORE + "/100.",
                count,
                "M4: " + context.regime.label,
                selected.name + "؛ لا يتم تخفيض الحد لإجبار إشارة."
            )
        }

        val directionLabel = if (selected.direction == "UP") "صعود UP" else "هبوط DOWN"
        val matchedNames = candidates.joinToString(" + ") { it.name }
        return diagnosticBase.copy(
            signal = selected.direction,
            rsi = null,
            emaTrend = context.direction ?: "محايد",
            macdTrend = "لا يُستخدم MACD في هذه النسخة",
            reason = directionLabel + " — " + selected.reason +
                "؛ سياق M4=" + context.regime.label +
                "؛ الجودة الفنية " + score + "/100 وليست احتمال ربح.",
            closedCandles = count,
            directionBias = directionLabel + " — سياق M4",
            strengthScore = score,
            instantTrend = "تأكيد دخول M1",
            overallTrend = "M4: " + context.regime.label +
                "؛ الاتجاه=" + (context.direction ?: "محايد"),
            strategyName = selected.name,
            trendFeature = if (selected.direction == "UP") 0.65 else -0.65,
            momentumFeature = if (selected.direction == "UP") 0.35 else -0.35,
            priceActionFeature = if (selected.direction == "UP") 0.70 else -0.70,
            secondaryFeature = 0.0,
            marketRegime = "M4: " + context.regime.label,
            falseBreakout = selected.falseBreakoutLabel,
            strategyConsensus = "إعدادات مكتملة: " + matchedNames +
                "؛ M4=" + context.regime.label +
                "؛ الاتجاه=" + selected.direction +
                "؛ كفاءة المسار=" + format(context.efficiency) +
                "؛ ATR ratio=" + format(context.volatilityRatio) + ".",
            volatilityRatio = context.volatilityRatio,
            modelPrediction = null
        )
    }

    private fun confirmFalseBreakout(
        history: List<VisualCandle>,
        trigger: VisualCandle,
        direction: String
    ): Int? {
        if (history.isEmpty() || direction !in setOf("UP", "DOWN") || !valid(trigger)) return null
        val sweepCandle = history.last()
        val previousClose = sweepCandle.close
        val sweepMidpoint = (sweepCandle.high + sweepCandle.low) / 2.0
        val atr = atr(history)
        if (!atr.isFinite() || atr <= 1e-9) return null
        val range = (trigger.high - trigger.low).coerceAtLeast(1e-9)
        val bodyRatio = abs(trigger.close - trigger.open) / range
        val closePosition = ((trigger.close - trigger.low) / range).coerceIn(0.0, 1.0)
        val rangeAtr = range / atr
        if (rangeAtr !in 0.12..1.90 || bodyRatio < 0.22) return null

        // Require displacement through the midpoint of the failed-break candle,
        // not merely a candle of the same colour with a marginal close.
        val up = direction == "UP" && trigger.close > trigger.open &&
            trigger.close > previousClose && trigger.close >= sweepMidpoint &&
            closePosition >= 0.62
        val down = direction == "DOWN" && trigger.close < trigger.open &&
            trigger.close < previousClose && trigger.close <= sweepMidpoint &&
            closePosition <= 0.38
        if (!up && !down) return null

        val directionalClose = if (up) closePosition else 1.0 - closePosition
        return (70.0 + bodyRatio * 15.0 + directionalClose * 15.0)
            .roundToInt().coerceIn(70, 100)
    }

    internal fun mapClosedBarsToQuotexMinutes(
        candles: List<VisualCandle>,
        quotexNowMillis: Long
    ): List<ScreenM1Candle>? {
        if (candles.isEmpty() || quotexNowMillis <= 0L || candles.any { !valid(it) }) return null
        val ordered = candles.sortedBy { it.x }
        if (ordered.zipWithNext().any { it.first.x >= it.second.x }) return null
        if (!hasConsistentHorizontalCadence(ordered)) return null
        val lastClosedMinute = Math.floorDiv(quotexNowMillis, 60_000L) * 60_000L - 60_000L
        val firstMinute = lastClosedMinute - (ordered.size - 1L) * 60_000L
        return ordered.mapIndexed { index, candle ->
            ScreenM1Candle(
                timestampMillis = firstMinute + index * 60_000L,
                open = candle.open,
                high = candle.high,
                low = candle.low,
                close = candle.close
            )
        }
    }

    internal fun hasConsistentHorizontalCadence(candles: List<VisualCandle>): Boolean {
        if (candles.size < 4) return false
        val gaps = candles.zipWithNext { a, b -> b.x - a.x }
        if (gaps.any { it <= 0 }) return false
        val typical = gaps.sorted()[gaps.size / 2].toDouble()
        return typical.isFinite() && typical > 0.0 &&
            gaps.all { it >= typical * 0.35 && it <= typical * 1.65 }
    }

    internal fun hasConsistentFormingCandleSpacing(
        closed: List<VisualCandle>,
        forming: VisualCandle
    ): Boolean {
        if (closed.size < 4 || !valid(forming)) return false
        val gaps = closed.zipWithNext { a, b -> b.x - a.x }
        if (gaps.any { it <= 0 }) return false
        val typical = gaps.sorted()[gaps.size / 2].toDouble()
        val formingGap = forming.x - closed.last().x
        return typical.isFinite() && typical > 0.0 && formingGap > 0 &&
            formingGap >= typical * 0.35 && formingGap <= typical * 1.65
    }

    private fun atr(bars: List<VisualCandle>): Double {
        if (bars.size < 2) return 0.0
        return bars.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(
                candle.high - candle.low,
                max(
                    abs(candle.high - bars[index - 1].close),
                    abs(candle.low - bars[index - 1].close)
                )
            )
        }.takeLast(14).average()
    }

    private fun format(value: Double): String =
        String.format(java.util.Locale.US, "%.2f", value)

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)
}
