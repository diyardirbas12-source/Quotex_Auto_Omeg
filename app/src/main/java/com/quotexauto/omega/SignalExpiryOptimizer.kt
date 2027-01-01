package com.quotexauto.omega

data class ExpiryHorizonMetric(
    val minutes: Int,
    val samples: Int,
    val wins: Int,
    val losses: Int,
    val draws: Int
) {
    val winRatePercent: Int
        get() = if (wins + losses == 0) 0 else (wins * 100.0 / (wins + losses)).toInt()
}

data class SignalExpiryRecommendation(
    val minutes: Int,
    val supported: Boolean,
    val metrics: List<ExpiryHorizonMetric>,
    val reason: String
)

/**
 * Walk-forward expiry study for the selected standalone engine.
 * It recommends a horizon only with enough historical observations; it does not
 * change the broker's expiry control or place trades.
 */
object SignalExpiryOptimizer {
    const val MIN_SAMPLES = 25
    private const val MAX_HORIZON = 3

    @Volatile private var cacheKey: String = ""
    @Volatile private var cacheValue: SignalExpiryRecommendation? = null

    @Synchronized
    fun optimize(strategyId: String, candles: List<VisualCandle>): SignalExpiryRecommendation {
        val history = candles.takeLast(AtlasStrategyRouter.MAX_HISTORY_CANDLES)
        val key = strategyId + "|" + history.size + "|" + history.hashCode()
        if (key == cacheKey) cacheValue?.let { return it }
        val engine = IndependentStrategyCatalogue.byId(strategyId)
        if (engine == null) {
            return SignalExpiryRecommendation(
                1, false, emptyList(),
                "لا تتوفر بيانات اختبار كافية لهذا المحرك المتخصص؛ يبقى انتهاء الدقيقة الافتراضي."
            )
        }
        if (history.size < engine.requiredCandles + MIN_SAMPLES + MAX_HORIZON ||
            history.any { !valid(it) }
        ) {
            return SignalExpiryRecommendation(
                1, false, emptyList(),
                "العينة التاريخية لا تكفي لاختبار مدد انتهاء متعددة؛ لا يُقترح تغيير المدة."
            )
        }

        val base = IndicatorEngine.waitDecision(
            "اختبار Walk-Forward مستقل لمدة الانتهاء؛ لا يدخل ضمن قرار الاتجاه الحالي.",
            history.size
        )
        val results = (1..MAX_HORIZON).map { horizon ->
            var wins = 0
            var losses = 0
            var draws = 0
            var index = engine.requiredCandles
            while (index + horizon - 1 < history.size) {
                val prefix = history.subList(0, index)
                val decision = engine.evaluateClosedSetup(prefix, base.copy(closedCandles = prefix.size))
                if (decision.signal == "UP" || decision.signal == "DOWN") {
                    val entry = prefix.last().close
                    val exit = history[index + horizon - 1].close
                    when (PaperOutcomeEvaluator.evaluate(decision.signal, entry, exit)) {
                        "WIN" -> wins++
                        "LOSS" -> losses++
                        "DRAW" -> draws++
                    }
                }
                index += MAX_HORIZON
            }
            ExpiryHorizonMetric(horizon, wins + losses + draws, wins, losses, draws)
        }
        val eligible = results.filter { metric ->
            metric.wins + metric.losses >= MIN_SAMPLES &&
                StrategyPerformanceRanking.wilsonLowerBound(
                    metric.wins, metric.wins + metric.losses
                ) > 0.50
        }
        val selected = eligible.maxWithOrNull(
            compareBy<ExpiryHorizonMetric> {
                StrategyPerformanceRanking.wilsonLowerBound(it.wins, it.wins + it.losses)
            }.thenBy { it.wins + it.losses }
        )
        val recommendation = if (selected == null) {
            SignalExpiryRecommendation(
                1, false, results,
                "لم تُثبت أي مدة انتهاء تفوقاً محافظاً في العينة خارج النافذة الحالية؛ بقيت دقيقة واحدة كافتراض."
            )
        } else {
            SignalExpiryRecommendation(
                selected.minutes, true, results,
                "المدة المرشحة " + selected.minutes + " دقيقة وفق اختبار Walk-Forward؛ نجاح تاريخي " +
                    selected.winRatePercent + "% من " + (selected.wins + selected.losses) +
                    " نتيجة حاسمة. هذه توصية اختبار وليست ضماناً."
            )
        }
        cacheKey = key
        cacheValue = recommendation
        return recommendation
    }

    @Synchronized
    fun resetCache() {
        cacheKey = ""
        cacheValue = null
    }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= maxOf(c.open, c.close) && c.low <= minOf(c.open, c.close)
}
