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
 * AUTO evaluates the closed-candle setup of every enabled engine in the
 * classified family (100 rule engines plus five specialist engines), ranks
 * only those eligible setups, and returns exactly one engine. The chosen
 * engine alone is later called with the live forming candle.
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

    @Synchronized
    fun select(
        context: Context,
        pair: String,
        closedCandles: List<VisualCandle>
    ): AtlasAutoSelectionResult {
        if (closedCandles.size < AtlasStrategyRouter.REQUIRED_CANDLES) {
            return AtlasAutoSelectionResult(
                null, "بيانات غير كافية", 0, 0,
                "AUTO يحتاج إلى " + AtlasStrategyRouter.REQUIRED_CANDLES +
                    " شمعة M1 مغلقة على الأقل؛ المتاح " + closedCandles.size + "."
            )
        }
        val state = IndependentMarketRegimeClassifier.classify(
            closedCandles, forming = null, selectCandidate = false
        )
        val family = IndependentStrategyPack100.familyFor(state.regime)
        if (family == null) {
            return AtlasAutoSelectionResult(
                null, state.regime.label, 0, 0,
                "لم يختر AUTO محركاً: حالة السوق " + state.regime.label +
                    " انتقالية أو شديدة التذبذب أو بياناتها غير كافية؛ لا يتم فرض استراتيجية."
            )
        }

        val last = closedCandles.last()
        val enabledIds = StrategyEnablementStore.enabledIds(context)
        val key = buildString {
            append(pair.trim().uppercase(Locale.ROOT))
            append('|').append(state.regime.name)
            append('|').append(last.trackId)
            append('|').append(last.x)
            append('|').append(String.format(Locale.US, "%.6f", last.close))
            append('|').append(enabledIds.sorted().joinToString(","))
        }
        if (key == cachedKey) cachedResult?.let { return it }

        val prefix = closedCandles.dropLast(1)
        val base = IndicatorEngine.waitDecision(
            "فحص إعداد AUTO من الشموع المغلقة فقط", prefix.size
        )
        val candidates = ArrayList<Candidate>(24)

        fun add(optionId: String, decision: IndicatorDecision) {
            if (decision.signal != "UP" && decision.signal != "DOWN") return
            val option = AtlasStrategyCatalogue.find(optionId) ?: return
            candidates.add(Candidate(option, decision))
        }

        IndependentStrategyPack100.qualifiedCandidates(
            family = family,
            bars = prefix,
            honorEnablement = true
        ).forEach { engine ->
            add(
                engine.id,
                engine.evaluate(
                    prefix,
                    last,
                    base,
                    minimumScore = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, engine.id, pair, state.regime.name
                    )
                )
            )
        }

        when (family) {
            IndependentStrategyFamily.TREND -> {
                if (StrategyEnablementStore.isEnabled("ALLIGATOR")) {
                    val tuning = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, "ALLIGATOR", pair, state.regime.name,
                        M1AlligatorStrategy.MIN_SCORE
                    )
                    add(
                        "ALLIGATOR",
                        M1AlligatorStrategy.evaluate(
                            visibleClosedCandles = prefix,
                            diagnosticBase = base,
                            formingCandle = last,
                            minimumScore = tuning
                        )
                    )
                }
                if (StrategyEnablementStore.isEnabled("SUPERTREND")) {
                    val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, "SUPERTREND", pair, state.regime.name, 75
                    )
                    add("SUPERTREND", SupertrendIndependentStrategy.evaluate(prefix, last, base, minimum))
                }
                if (StrategyEnablementStore.isEnabled("MOVING_AVERAGE")) {
                    val pairTuning = BollingerMaAdaptiveLearner.tuning(
                        context, MovingAverageOnlyStrategy.SETUP_KEY, pair
                    )
                    val regimeMinimum = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, "MOVING_AVERAGE", pair, state.regime.name, pairTuning.minimumScore
                    )
                    val tuning = pairTuning.copy(minimumScore = regimeMinimum)
                    add("MOVING_AVERAGE", MovingAverageOnlyStrategy.evaluate(prefix, last, tuning, base))
                }
            }
            IndependentStrategyFamily.RANGE -> {
                if (StrategyEnablementStore.isEnabled("BOLLINGER")) {
                    val pairTuning = BollingerMaAdaptiveLearner.tuning(
                        context, BollingerBandsOnlyStrategy.SETUP_KEY, pair
                    )
                    val regimeMinimum = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, "BOLLINGER", pair, state.regime.name, pairTuning.minimumScore
                    )
                    val tuning = pairTuning.copy(minimumScore = regimeMinimum)
                    add("BOLLINGER", BollingerBandsOnlyStrategy.evaluate(prefix, last, tuning, base))
                }
            }
            IndependentStrategyFamily.MOMENTUM -> {
                if (StrategyEnablementStore.isEnabled("MACD_HISTOGRAM")) {
                    val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, "MACD_HISTOGRAM", pair, state.regime.name, 75
                    )
                    add("MACD_HISTOGRAM", MacdHistogramIndependentStrategy.evaluate(prefix, last, base, minimum))
                }
            }
            IndependentStrategyFamily.BREAKOUT,
            IndependentStrategyFamily.REVERSAL -> Unit
        }

        if (candidates.isEmpty()) {
            val result = AtlasAutoSelectionResult(
                null,
                state.regime.label,
                0,
                0,
                "حالة السوق: " + state.regime.label +
                    ". فُحصت محركات الفئة المؤهلة، لكن لم ينتج أي منها إعداداً مغلقاً صالحاً؛ يستمر الانتظار دون فرض إشارة."
            )
            cachedKey = key
            cachedResult = result
            return result
        }

        val ranked = StrategyPerformanceRanking.selectBest(
            candidates = candidates.map {
                StrategyPerformanceRanking.CandidateScore(
                    strategyName = it.option.name,
                    setupScore = it.decision.strengthScore
                )
            },
            marketRegime = state.regime.label,
            context = context,
            pair = pair
        )
        val selected = ranked?.let { choice -> candidates.firstOrNull { it.option.name == choice.strategyName } }
        val result = if (ranked == null || selected == null) {
            AtlasAutoSelectionResult(
                null, state.regime.label, 0, 0,
                "تعذر ترتيب المرشحين المؤهلين؛ لم يصدر AUTO إشارة بديلة."
            )
        } else {
            AtlasAutoSelectionResult(
                option = selected.option,
                marketRegime = state.regime.label,
                setupScore = selected.decision.strengthScore,
                historicalSamples = ranked.samples,
                explanation = "AUTO: حالة السوق " + state.regime.label +
                    "؛ فُحص " + candidates.size + " إعداداً مؤهلاً واختير محرك واحد: " +
                    selected.option.name + "؛ جودة الإعداد=" + ranked.setupScore +
                    "/100؛ درجة الترتيب=" + String.format(Locale.US, "%.1f", ranked.combinedScore) +
                    "/100؛ عينات هذا الزوج/النظام=" + ranked.samples +
                    ". " + ranked.explanation
            )
        }
        cachedKey = key
        cachedResult = result
        return result
    }

    @Synchronized
    fun reset() {
        cachedKey = ""
        cachedResult = null
    }
}
