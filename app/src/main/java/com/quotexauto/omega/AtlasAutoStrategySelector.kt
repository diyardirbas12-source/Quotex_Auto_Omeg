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
        // Once a valid engine is selected during an M1 source candle, hold it
        // until that candle ends. Image/OCR jitter must not rotate AUTO engines.
        if (minuteIntervalId != null) {
            minuteSelectionLatch.current(pair, minuteIntervalId)?.let { return it }
        }
        fun retainForMinute(result: AtlasAutoSelectionResult): AtlasAutoSelectionResult =
            if (minuteIntervalId == null) result
            else minuteSelectionLatch.lock(pair, minuteIntervalId, result)

        if (closedCandles.size < AtlasStrategyRouter.REQUIRED_CANDLES) {
            return AtlasAutoSelectionResult(
                null, "بيانات غير كافية", 0, 0,
                "AUTO يحتاج إلى " + AtlasStrategyRouter.REQUIRED_CANDLES +
                    " شمعة M1 مغلقة على الأقل؛ المتاح " + closedCandles.size + "."
            )
        }

        // The closed history is stable throughout the forming minute. Return
        // the cached decision before classifying/ranking 100 engines on every
        // screen frame; recompute only when history, pair or enablement changes.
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

        // Refresh enablement before classification so disabled engines cannot
        // make an otherwise unavailable special regime appear eligible.
        val state = IndependentMarketRegimeClassifier.classify(
            closedCandles, forming = null, selectCandidate = false
        )
        val regime = resolveRegime(state)
        val family = IndependentStrategyPack100.familyFor(regime)
        if (family == null) {
            return AtlasAutoSelectionResult(
                null, regime.label, 0, 0,
                "AUTO لم يختر محركاً بسبب تذبذب شديد أو بيانات غير كافية؛ لم تُلغَ شروط سلامة السوق."
            )
        }

        val setupBase = IndicatorEngine.waitDecision(
            "ترتيب الإعدادات المغلقة لهذه الفئة دون اشتراط شمعة تأكيد ثانية",
            closedCandles.size
        )
        val livePrefix = closedCandles.dropLast(1)
        val candidates = ArrayList<Candidate>(120)

        fun add(optionId: String, decision: IndicatorDecision) {
            if (decision.signal != "UP" && decision.signal != "DOWN") return
            val option = AtlasStrategyCatalogue.find(optionId) ?: return

            // Apply the same adaptive gate during shortlist ranking and final
            // live evaluation. AUTO should not shortlist a weak engine only
            // to have that engine rejected a moment later during publication.
            val baseMinimum = when (optionId) {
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
            val adaptiveMinimum = IndependentStrategyAdaptiveLearner.minimumScore(
                context, optionId, pair, regime.name, baseMinimum
            )
            if (decision.strengthScore < adaptiveMinimum) return
            candidates.add(Candidate(option, decision))
        }

        // All 100 rule engines are ranked on the complete closed-candle history.
        // The currently forming candle will be checked later, exactly once, by
        // the winning engine in AtlasStrategyRouter.
        IndependentStrategyPack100.qualifiedCandidates(
            family = family,
            bars = closedCandles,
            honorEnablement = true
        ).forEach { engine ->
            add(
                engine.id,
                engine.evaluateClosedSetup(closedCandles, setupBase)
            )
        }

        // Specialist engines expose their own independent setup logic. Where
        // a specialist API requires a trigger candle, use the latest closed bar
        // for shortlist discovery; live publication still rechecks the new
        // forming candle in the selected engine only.
        when (family) {
            IndependentStrategyFamily.TREND -> {
                if ("ALLIGATOR" in enabledIds) {
                    val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, "ALLIGATOR", pair, regime.name,
                        M1AlligatorStrategy.MIN_SCORE
                    )
                    add(
                        "ALLIGATOR",
                        M1AlligatorStrategy.evaluate(
                            visibleClosedCandles = closedCandles,
                            diagnosticBase = setupBase,
                            formingCandle = null,
                            minimumScore = minimum
                        )
                    )
                }
                if ("SUPERTREND" in enabledIds && livePrefix.size >= 50) {
                    val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, "SUPERTREND", pair, regime.name, 70
                    )
                    add(
                        "SUPERTREND",
                        SupertrendIndependentStrategy.evaluate(
                            livePrefix, lastClosed, setupBase, minimum
                        )
                    )
                }
                if ("MOVING_AVERAGE" in enabledIds && livePrefix.size >= 35) {
                    val pairTuning = BollingerMaAdaptiveLearner.tuning(
                        context, MovingAverageOnlyStrategy.SETUP_KEY, pair
                    )
                    val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, "MOVING_AVERAGE", pair, regime.name, pairTuning.minimumScore
                    )
                    add(
                        "MOVING_AVERAGE",
                        MovingAverageOnlyStrategy.evaluate(
                            livePrefix,
                            lastClosed,
                            pairTuning.copy(minimumScore = minimum),
                            setupBase
                        )
                    )
                }
            }
            IndependentStrategyFamily.RANGE -> {
                if ("BOLLINGER" in enabledIds && livePrefix.size >= 35) {
                    val pairTuning = BollingerMaAdaptiveLearner.tuning(
                        context, BollingerBandsOnlyStrategy.SETUP_KEY, pair
                    )
                    val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, "BOLLINGER", pair, regime.name, pairTuning.minimumScore
                    )
                    add(
                        "BOLLINGER",
                        BollingerBandsOnlyStrategy.evaluate(
                            livePrefix,
                            lastClosed,
                            pairTuning.copy(minimumScore = minimum),
                            setupBase
                        )
                    )
                }
            }
            IndependentStrategyFamily.MOMENTUM -> {
                if ("MACD_HISTOGRAM" in enabledIds && livePrefix.size >= 50) {
                    val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                        context, "MACD_HISTOGRAM", pair, regime.name, 70
                    )
                    add(
                        "MACD_HISTOGRAM",
                        MacdHistogramIndependentStrategy.evaluate(
                            livePrefix, lastClosed, setupBase, minimum
                        )
                    )
                }
            }
            IndependentStrategyFamily.BREAKOUT,
            IndependentStrategyFamily.REVERSAL -> Unit
        }

        if (candidates.isEmpty()) {
            val result = AtlasAutoSelectionResult(
                null,
                regime.label,
                0,
                0,
                "حالة السوق: " + regime.label +
                    ". لم يظهر إعداد مغلق صالح داخل هذه الفئة حتى الآن؛ لم تُفرض إشارة، ويستمر الفحص على الشموع التالية."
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
                "لم يتبقَّ محرك قابل للاختيار بعد فحص الأداء؛ إذا كان العائد الصافي محفوظاً فقد تم إيقاف المرشحين الذين أظهرت آخر نتائجهم دليلاً إحصائياً على أداء دون حد التعادل. أعد اختبار المحرك يدوياً على بيانات جديدة."
            )
        } else {
            val transitionNote = if (state.regime == IndependentMarketRegime.TRANSITIONAL) {
                "التصنيف الأولي انتقالي، فتم توجيهه إلى الفئة الأقرب (" + regime.label + ") بدلاً من إيقاف AUTO. "
            } else ""
            AtlasAutoSelectionResult(
                option = selected.option,
                marketRegime = regime.label,
                setupScore = selected.decision.strengthScore,
                historicalSamples = ranked.samples,
                explanation = "AUTO: " + transitionNote +
                    "حالة السوق " + regime.label +
                    "؛ فُحص " + candidates.size + " إعداداً مغلقاً واختير محرك واحد: " +
                    selected.option.name + "؛ جودة الإعداد=" + ranked.setupScore +
                    "/100؛ درجة الترتيب=" + String.format(Locale.US, "%.1f", ranked.combinedScore) +
                    "/100؛ عينات هذا الزوج/النظام=" + ranked.samples +
                    ". " + ranked.explanation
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
