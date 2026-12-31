package com.quotexauto.omega

import android.content.Context
import java.util.Locale

data class AtlasAutoSelectionResult(
    val option: AtlasStrategyOption?,
    val marketRegime: String,
    val setupScore: Int,
    val historicalSamples: Int,
    val explanation: String
)

/**
 * AUTO selects from closed-candle setups first. A selected engine then receives
 * the actual forming candle once, at live evaluation time. This avoids making
 * the most recent closed candle act as an extra confirmation before selection.
 */
object AtlasAutoStrategySelector {
    private data class Candidate(
        val option: AtlasStrategyOption,
        val decision: IndicatorDecision
    )

    @Volatile
    private var cachedKey: String = ""

    @Volatile
    private var cachedResult: AtlasAutoSelectionResult? = null

    /** Transitional markets are routed to their nearest usable family instead of blocking AUTO. */
    internal fun resolveRegime(state: MarketStrategyState): IndependentMarketRegime =
        when (state.regime) {
            IndependentMarketRegime.TRANSITIONAL ->
                if (state.efficiencyRatio >= 0.40 && state.displacementAtr >= 0.62) {
                    IndependentMarketRegime.TREND
                } else {
                    IndependentMarketRegime.RANGE
                }
            else -> state.regime
        }

    private val minuteSelectionLatch = MinuteAutoSelectionLatch()

    @Synchronized
    fun select(
        context: Context,
        pair: String,
        closedCandles: List<VisualCandle>,
        minuteIntervalId: Long? = null
    ): AtlasAutoSelectionResult {
        // The first valid selection is held for the complete source M1 interval.
        if (minuteIntervalId != null) {
            minuteSelectionLatch.current(pair, minuteIntervalId)?.let { return it }
        }
        fun retainForMinute(result: AtlasAutoSelectionResult): AtlasAutoSelectionResult =
            if (minuteIntervalId == null) result else minuteSelectionLatch.lock(pair, minuteIntervalId, result)

        if (closedCandles.size < AtlasStrategyRouter.REQUIRED_CANDLES) {
            return AtlasAutoSelectionResult(
                null, "بيانات غير كافية", 0, 0,
                "AUTO ADAPTIVE 10 يحتاج إلى " + AtlasStrategyRouter.REQUIRED_CANDLES +
                    " شمعة M1 مغلقة على الأقل؛ المتاح " + closedCandles.size + "."
            )
        }

        val lastClosed = closedCandles.last()
        val enabledIds = StrategyEnablementStore.enabledIds(context)
        val key = buildString {
            append(pair.trim().uppercase(Locale.ROOT))
            append('|').append(minuteIntervalId ?: "NO_MINUTE")
            append('|').append(closedCandles.size)
            append('|').append(closedCandles.hashCode())
            append('|').append(lastClosed.trackId)
            append('|').append(lastClosed.x)
            append('|').append(enabledIds.sorted().joinToString(","))
        }
        if (key == cachedKey) cachedResult?.let { return retainForMinute(it) }

        val state = AutoAdaptiveTenMarketClassifier.classify(closedCandles)
        val regime = state.regime
        val candidateIds = AutoAdaptiveTenStrategyRegistry.candidateIdsFor(regime)
        if (candidateIds.isEmpty()) {
            val result = AtlasAutoSelectionResult(
                null, regime.label, 0, 0,
                "AUTO ADAPTIVE 10: حالة السوق هي " + regime.label +
                    "؛ لا توجد استراتيجية دخول مناسبة لهذه الحالة أو أن البيانات لا تسمح بدخول منضبط. لم تُفرض إشارة."
            )
            cachedKey = key
            cachedResult = result
            return retainForMinute(result)
        }

        val setupBase = IndicatorEngine.waitDecision(
            "ترتيب إعدادات AUTO ADAPTIVE 10 من الشموع المغلقة؛ كل محرك مستقل.",
            closedCandles.size
        )
        val livePrefix = closedCandles.dropLast(1)
        val candidates = ArrayList<Candidate>(candidateIds.size)

        fun baseMinimum(optionId: String): Int = when (optionId) {
            "ALLIGATOR" -> M1AlligatorStrategy.MIN_SCORE
            "MACD_HISTOGRAM", "SUPERTREND" -> 70
            "BOLLINGER" -> BollingerMaAdaptiveLearner.tuning(
                context, BollingerBandsOnlyStrategy.SETUP_KEY, pair
            ).minimumScore
            "MOVING_AVERAGE" -> BollingerMaAdaptiveLearner.tuning(
                context, MovingAverageOnlyStrategy.SETUP_KEY, pair
            ).minimumScore
            else -> 56
        }

        fun add(optionId: String, decision: IndicatorDecision, minimumScore: Int) {
            if (decision.signal != "UP" && decision.signal != "DOWN") return
            val option = AtlasStrategyCatalogue.find(optionId) ?: return
            if (decision.strengthScore < minimumScore) return
            candidates.add(Candidate(option, decision))
        }

        candidateIds.forEach { optionId ->
            if (optionId !in enabledIds) return@forEach

            val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                context, optionId, pair, regime.name, baseMinimum(optionId)
            )

            val decision: IndicatorDecision? = when (optionId) {
                "ALLIGATOR" -> M1AlligatorStrategy.evaluate(
                    visibleClosedCandles = closedCandles,
                    diagnosticBase = setupBase,
                    formingCandle = null,
                    minimumScore = minimum
                )

                "SUPERTREND" -> if (livePrefix.size >= 50) {
                    SupertrendIndependentStrategy.evaluate(
                        livePrefix, lastClosed, setupBase, minimum
                    )
                } else null

                "MACD_HISTOGRAM" -> if (livePrefix.size >= 50) {
                    MacdHistogramIndependentStrategy.evaluate(
                        livePrefix, lastClosed, setupBase, minimum
                    )
                } else null

                "BOLLINGER" -> if (livePrefix.size >= 35) {
                    val tuning = BollingerMaAdaptiveLearner.tuning(
                        context, BollingerBandsOnlyStrategy.SETUP_KEY, pair
                    )
                    BollingerBandsOnlyStrategy.evaluate(
                        livePrefix, lastClosed, tuning.copy(minimumScore = minimum), setupBase
                    )
                } else null

                "MOVING_AVERAGE" -> if (livePrefix.size >= 35) {
                    val tuning = BollingerMaAdaptiveLearner.tuning(
                        context, MovingAverageOnlyStrategy.SETUP_KEY, pair
                    )
                    MovingAverageOnlyStrategy.evaluate(
                        livePrefix, lastClosed, tuning.copy(minimumScore = minimum), setupBase
                    )
                } else null

                else -> {
                    val engine = IndependentStrategyCatalogue.byId(optionId)
                    if (engine != null && closedCandles.size >= engine.requiredCandles) {
                        engine.evaluateClosedSetup(closedCandles, setupBase)
                    } else null
                }
            }

            if (decision != null) add(optionId, decision, minimum)
        }

        if (candidates.isEmpty()) {
            val result = AtlasAutoSelectionResult(
                null, regime.label, 0, 0,
                "AUTO ADAPTIVE 10: حالة السوق " + regime.label +
                    "؛ فُحصت " + candidateIds.size +
                    " محركات مستقلة مناسبة، لكن لم ينتج أي منها إعدادًا مغلقًا صالحًا بدرجة كافية. لا توجد إشارة دخول."
            )
            cachedKey = key
            cachedResult = result
            return retainForMinute(result)
        }

        val ranked = StrategyPerformanceRanking.selectBest(
            candidates = candidates.map {
                StrategyPerformanceRanking.CandidateScore(
                    strategyName = it.option.name,
                    setupScore = it.decision.strengthScore
                )
            },
            marketRegime = regime.label,
            context = context,
            pair = pair
        )
        val selected = ranked?.let { choice ->
            candidates.firstOrNull { it.option.name == choice.strategyName }
        }

        val result = if (ranked == null || selected == null) {
            AtlasAutoSelectionResult(
                null, regime.label, 0, 0,
                "AUTO ADAPTIVE 10 لم يجد محركًا مؤهلاً بعد تقييم الأداء الخاص بالزوج؛ لم تُصدر إشارة."
            )
        } else {
            AtlasAutoSelectionResult(
                option = selected.option,
                marketRegime = regime.label,
                setupScore = selected.decision.strengthScore,
                historicalSamples = ranked.samples,
                explanation = "AUTO ADAPTIVE 10: حالة السوق " + regime.label +
                    "؛ فُحصت " + candidates.size + " إعدادات مؤهلة من أصل " +
                    candidateIds.size + " محركات مطابقة لهذه الحالة؛ اختير محرك واحد فقط: " +
                    AutoAdaptiveTenStrategyRegistry.displayName(selected.option.id) +
                    "؛ جودة الإعداد=" + ranked.setupScore +
                    "/100؛ درجة الترتيب=" + String.format(Locale.US, "%.1f", ranked.combinedScore) +
                    "/100؛ عينات هذا الزوج/النظام=" + ranked.samples +
                    ". " + ranked.explanation +
                    " لا تدخل نتائج أي استراتيجية أخرى في اتجاه الإشارة."
            )
        }
        cachedKey = key
        cachedResult = result
        return retainForMinute(result)
    }
    @Synchronized
    fun reset() {
        cachedKey = ""
        cachedResult = null
        minuteSelectionLatch.reset()
    }
}
