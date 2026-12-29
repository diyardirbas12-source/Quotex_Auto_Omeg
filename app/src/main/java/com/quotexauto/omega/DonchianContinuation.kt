package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.roundToInt

object DonchianContinuation {
    const val NAME = "Donchian ATR Breakout"
    fun evaluate(bars: List<VisualCandle>, forming: VisualCandle?, base: IndicatorDecision,
                 weights: StrategyWeights = StrategyWeights.DEFAULT): IndicatorDecision {
        fun scan() = M1AlligatorStrategy.waitDecision("Donchian: لا يوجد اختراق مؤكد.", bars.size)
        if (bars.size < 50 || forming == null) return scan()
        val c = bars.takeLast(50)
        fun valid(v: VisualCandle) = v.open.isFinite() && v.high.isFinite() &&
            v.low.isFinite() && v.close.isFinite() && v.high > v.low &&
            v.high >= maxOf(v.open,v.close) && v.low <= minOf(v.open,v.close)
        if (c.any { !valid(it) } || !valid(forming) ||
            c.zipWithNext().any { it.first.x >= it.second.x } || forming.x <= c.last().x) return scan()
        val prior = c.dropLast(1).takeLast(20)
        val last = c.last()
        val upper = prior.maxOf { it.high }
        val lower = prior.minOf { it.low }
        val ranges = c.zipWithNext().map { (a,b) ->
            maxOf(b.high-b.low, abs(b.high-a.close), abs(b.low-a.close))
        }
        val atr = ranges.takeLast(14).average().coerceAtLeast(1e-8)
        val normal = ranges.average().coerceAtLeast(1e-8)
        val ratio = atr / normal
        if (ratio !in 0.65..1.8 || upper-lower > 6.0*atr) return scan()
        val direction = when {
            last.close > upper && last.close > last.open && forming.close > upper -> "UP"
            last.close < lower && last.close < last.open && forming.close < lower -> "DOWN"
            else -> return scan()
        }
        val distance = if (direction == "UP") last.close-upper else lower-last.close
        val body = abs(last.close-last.open)/(last.high-last.low)
        if (distance < 0.08*atr || distance > 1.2*atr || body < 0.55) return scan()
        val trend = (distance/atr).coerceIn(0.0,1.0)
        val momentum = body.coerceIn(0.0,1.0)
        val secondary = (1.0-abs(1.0-ratio)).coerceIn(0.0,1.0)
        val score = (62 + 14*trend + 15*momentum + 9*secondary).roundToInt().coerceIn(0,100)
        if (score < M1AlligatorStrategy.MIN_SCORE) return scan()
        val sign = if (direction == "UP") 1.0 else -1.0
        val w = weights.takeIf { StrategyWeightMath.areValid(it) } ?: StrategyWeights.DEFAULT
        val d = StrategyWeights.DEFAULT
        val delta = if (w.isAdaptive) (60.0 * (
            w.trend*trend + w.momentum*momentum + w.priceAction*body + w.secondary*secondary -
            (d.trend*trend + d.momentum*momentum + d.priceAction*body + d.secondary*secondary)
        )).roundToInt().coerceIn(-5,5) else 0
        val adjusted = (score+delta).coerceIn(0,100)
        if (adjusted < M1AlligatorStrategy.MIN_SCORE) return scan()
        return base.copy(signal=direction, strengthScore=adjusted, strategyName=NAME,
            directionBias=direction, closedCandles=bars.size, volatilityRatio=ratio,
            trendFeature=sign*trend, momentumFeature=sign*momentum,
            priceActionFeature=sign*body, secondaryFeature=sign*secondary,
            reason="Donchian 20 + ATR: اختراق مغلق مع استمرار خارج النطاق؛ توافق فني وليس احتمال ربح.",
            strategyConsensus="Donchian؛ أمثلة التعلم " + w.trainedExamples + "؛ تعديل " + delta)
    }
}

object TwoStrategySelector {
    // Legacy selector only; the live five-strategy router uses its own adaptive threshold.
    private const val MIN_STRATEGY_SCORE = 82

    /**
     * Conservative arbitration:
     * - M4 must provide a directional context.
     * - Every strong M1 candidate is considered; a strong opposite candidate vetoes entry.
     * - Only candidates agreeing with M4 can be selected.
     * - Weak/SCAN candidates neither vote nor create a forced direction.
     */
    fun select(
        a: IndicatorDecision,
        b: IndicatorDecision,
        m4: IndicatorDecision?,
        additionalCandidates: List<IndicatorDecision> = emptyList()
    ): IndicatorDecision {
        val candidates = listOf(a, b) + additionalCandidates
        val candleCount = candidates.maxOfOrNull { it.closedCandles } ?: 0

        fun wait(reason: String, details: String): IndicatorDecision =
            M1AlligatorStrategy.waitDecision(reason, candleCount).copy(
                overallTrend = m4?.overallTrend ?: "اتجاه M4 غير متاح",
                marketRegime = m4?.marketRegime ?: "سياق M4 غير متاح",
                strategyConsensus = details
            )

        if (m4 == null || m4.signal !in setOf("UP", "DOWN") ||
            m4.strengthScore < FourMinuteTrendEntryEngine.MIN_CONTEXT_SCORE
        ) {
            return wait(
                "سياق الأربع دقائق غير حاسم؛ تم تعليق جميع إشارات M1.",
                "M4 لم يجتز حد السياق؛ لا يسمح لأي استراتيجية منفردة بفرض اتجاه."
            )
        }

        val strong = candidates.filter {
            it.signal in setOf("UP", "DOWN") &&
                it.strengthScore >= MIN_STRATEGY_SCORE
        }
        if (strong.isEmpty()) {
            return wait(
                "لا توجد استراتيجية M1 اجتازت حد التوافق الفني.",
                "لا مرشحين أقوياء؛ الاستراتيجيات غير المكتملة لا تصوّت."
            )
        }

        val strongDirections = strong.map { it.signal }.distinct()
        val candidateSummary = strong.joinToString(" | ") {
            (it.strategyName.ifBlank { "استراتيجية غير مسماة" }) +
                " " + it.signal + " " + it.strengthScore + "/100"
        }

        if (strongDirections.size > 1) {
            return wait(
                "تعارض مباشر بين استراتيجيات M1 قوية؛ أُلغيت إشارة هذه الدقيقة بدلاً من اختيار صاحبة الدرجة الأعلى.",
                "حظر تعارض: " + candidateSummary + " | سياق M4=" + m4.signal
            )
        }

        val direction = strongDirections.single()
        if (direction != m4.signal) {
            return wait(
                "إشارات M1 القوية لا تتفق مع اتجاه M4؛ تم حجب الدخول.",
                "مرشحو M1: " + candidateSummary + " | اتجاه M4=" + m4.signal
            )
        }

        val selected = strong.maxByOrNull { it.strengthScore }
            ?: return wait("لم يتم اختيار مرشح صالح.", "لا توجد نتيجة تحكيم.")
        val supportingNames = strong.map { it.strategyName }.distinct().joinToString(" + ")

        return selected.copy(
            overallTrend = m4.overallTrend,
            marketRegime = m4.marketRegime,
            strategyConsensus =
                "تحكيم صارم: كل المرشحين الأقوياء متفقون مع M4 ولا يوجد مرشح قوي معاكس. " +
                "المختارة: " + selected.strategyName +
                " | المؤيدون: " + supportingNames +
                " | " + candidateSummary +
                " | M4=" + m4.signal + " " + m4.strengthScore + "/100."
        )
    }
}
