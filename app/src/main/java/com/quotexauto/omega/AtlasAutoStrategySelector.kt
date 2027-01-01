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
    private val strategyOwnerLatch = StrategyOwnerLatch()
    private var closedSetupCacheKey: String = ""
    private var closedSetupCacheIds: Set<String> = emptySet()
    private const val DIVERSITY_LOOKBACK = 64
    private const val MAX_DIVERSITY_CANDIDATES = 128
    private var restoredOwnerPair: String = ""
    private var fingerprintCacheKey: String = ""
    private var fingerprintCache: Map<String, List<String?>> = emptyMap()

    @Synchronized
    fun select(
        context: Context,
        pair: String,
        closedCandles: List<VisualCandle>,
        formingCandle: VisualCandle?,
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
                "AUTO ADAPTIVE 100 يحتاج إلى " + AtlasStrategyRouter.REQUIRED_CANDLES +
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
            append('|').append(formingFingerprint(formingCandle))
            append('|').append(enabledIds.sorted().joinToString(","))
        }
        if (key == cachedKey) cachedResult?.let { return retainForMinute(it) }

        val state = AutoAdaptiveTenMarketClassifier.classify(closedCandles, formingCandle)
        val regime = state.regime

        if (regime in setOf(
                AutoAdaptiveTenRegime.LOW_VOLATILITY,
                AutoAdaptiveTenRegime.ABNORMAL_VOLATILITY,
                AutoAdaptiveTenRegime.TRANSITIONAL,
                AutoAdaptiveTenRegime.INSUFFICIENT_DATA
            )
        ) {
            val result = AtlasAutoSelectionResult(
                null, regime.label, 0, 0,
                "AUTO ADAPTIVE 100: حالة السوق " + regime.label +
                    " غير مناسبة للدخول؛ تم إيقاف الإشارات دون تغيير المحرك المسؤول."
            )
            cachedKey = key
            cachedResult = result
            return retainForMinute(result)
        }

        val pairKey = pair.trim().uppercase(Locale.ROOT)
        if (pairKey.isNotBlank() && pairKey != "غير محدد" && pairKey != restoredOwnerPair) {
            strategyOwnerLatch.reset()
            AtlasStrategyOwnerPersistence.read(context, pair)?.let { persisted ->
                strategyOwnerLatch.restore(pair, persisted)
            }
            restoredOwnerPair = pairKey
        }
        val ownerState = if (minuteIntervalId != null &&
            !pair.equals("غير محدد", ignoreCase = true)
        ) {
            strategyOwnerLatch.observe(pair, minuteIntervalId, regime.name, enabledIds)
                .also { AtlasStrategyOwnerPersistence.write(context, pair, it) }
        } else null

        var ownerStopReason: String? = null
        ownerState?.strategyId?.let { ownerId ->
            val ownerOption = AtlasStrategyCatalogue.find(ownerId)
            if (ownerOption != null) {
                val committedLabel = AutoAdaptiveTenRegime.values()
                    .firstOrNull { it.name == ownerState.committedRegime }?.label
                    ?: regime.label
                val payoutAdmission = PayoutAwareSignalGate.evaluate(
                    context, pair, ownerOption.name, committedLabel
                )
                if (payoutAdmission.allowed) {
                    val pendingLabel = ownerState.pendingRegime?.let { pending ->
                        AutoAdaptiveTenRegime.values().firstOrNull { it.name == pending }?.label ?: pending
                    }
                    val explanation = if (pendingLabel == null) {
                        "لن يتغير المحرك لمجرد ظهور مرشح آخر؛ ستُقيّم هذه الاستراتيجية وحدها."
                    } else {
                        "رُصد تغير محتمل إلى " + pendingLabel +
                            "؛ يبقى المحرك الحالي مسؤولاً حتى تأكيد الحالة الجديدة عبر فترتي M1 متتاليتين."
                    }
                    val result = AtlasAutoSelectionResult(
                        ownerOption, committedLabel, 0, 0,
                        "AUTO ADAPTIVE 100: المحرك المسؤول المقفل هو " + ownerOption.name +
                            " للزوج " + pair + " وحالة السوق " + committedLabel + ". " + explanation
                    )
                    cachedKey = key
                    cachedResult = result
                    return retainForMinute(result)
                } else {
                    // A statistically paused owner must not bypass admission merely
                    // because it was durably selected in an earlier M1 interval.
                    ownerStopReason = ownerOption.name + ": " + payoutAdmission.reason
                    strategyOwnerLatch.reset()
                    AtlasStrategyOwnerPersistence.clear(context, pair)
                }
            }
        }

        val candidateIds = AtlasAutoStrategyPool.candidateIdsFor(regime)
        if (candidateIds.isEmpty()) {
            val result = AtlasAutoSelectionResult(
                null, regime.label, 0, 0,
                "AUTO ADAPTIVE 100: حالة السوق هي " + regime.label +
                    "؛ لا توجد استراتيجية دخول مناسبة لهذه الحالة أو أن البيانات لا تسمح بدخول منضبط. لم تُفرض إشارة."
            )
            cachedKey = key
            cachedResult = result
            return retainForMinute(result)
        }

        val setupBase = IndicatorEngine.waitDecision(
            "ترتيب إعدادات AUTO ADAPTIVE 100 من الشموع المغلقة؛ كل محرك مستقل.",
            closedCandles.size
        )
        val candidates = ArrayList<Candidate>(candidateIds.size)
        val attemptDiagnostics = ArrayList<String>(candidateIds.size)
        ownerStopReason?.let(attemptDiagnostics::add)

        // AUTO candidates must clear the same minimum quality floor as manual entries.
        // This is a technical score, not a probability of winning.
        fun baseMinimum(optionId: String): Int = StrategySignalAdmission.MINIMUM_ENTRY_SCORE

        fun add(optionId: String, decision: IndicatorDecision, minimumScore: Int) {
            val option = AtlasStrategyCatalogue.find(optionId) ?: return
            val directionalAndQualified =
                (decision.signal == "UP" || decision.signal == "DOWN") &&
                    decision.strengthScore >= minimumScore
            if (directionalAndQualified) {
                // Screen out engines whose pair/regime evidence has already crossed
                // the conservative statistical stop. This happens before ranking,
                // so AUTO can select another qualified independent engine instead
                // of choosing a paused engine and then returning WAIT at publication.
                val payoutAdmission = PayoutAwareSignalGate.evaluate(
                    context, pair, option.name, decision.marketRegime
                )
                if (payoutAdmission.allowed) {
                    candidates.add(Candidate(option, decision))
                } else {
                    attemptDiagnostics.add(
                        AtlasAutoStrategyPool.displayName(optionId) + ": " + payoutAdmission.reason
                    )
                }
            } else {
                val reason = decision.reason.replace('\n', ' ').take(104)
                attemptDiagnostics.add(
                    AtlasAutoStrategyPool.displayName(optionId) +
                        ": " + reason + " [" + decision.strengthScore + "/100]"
                )
            }
        }

        val closedEligibleIds = closedSetupEligibleIds(
            context, pair, closedCandles, regime, candidateIds, enabledIds, minuteIntervalId
        )
        candidateIds.forEach { optionId ->
            if (optionId !in enabledIds) {
                attemptDiagnostics.add(AtlasAutoStrategyPool.displayName(optionId) + ": معطّلة يدويًا.")
                return@forEach
            }
            if (optionId !in closedEligibleIds) {
                attemptDiagnostics.add(AtlasAutoStrategyPool.displayName(optionId) + ": لا يوجد إعداد مؤهل في الشموع المغلقة.")
                return@forEach
            }
            val engine = IndependentStrategyCatalogue.byId(optionId)
            if (engine == null) {
                attemptDiagnostics.add(optionId + ": المحرك غير موجود في كتالوج المئة.")
                return@forEach
            }
            val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                context, optionId, pair, regime.name, baseMinimum(optionId)
            )
            val decision = engine.evaluate(
                closedCandles, formingCandle, setupBase, minimumScore = minimum
            )
            add(optionId, decision, minimum)
        }

        if (candidates.isEmpty()) {
            val result = AtlasAutoSelectionResult(
                null, regime.label, 0, 0,
                "AUTO ADAPTIVE 100: حالة السوق " + regime.label +
                    "؛ فُحصت " + candidateIds.size +
                    " محركات مستقلة على الشموع المغلقة والشمعة الجارية، ولم يجتز أي إعداد شروطه. " +
                    state.liveDiagnostic + " تفاصيل الفحص: " +
                    attemptDiagnostics.take(3).joinToString(" | ") +
                    ". نتيجة WAIT ليست إشارة بيع أو شراء؛ ستُعاد المحاولة عند تغير OHLC."
            )
            cachedKey = key
            cachedResult = result
            return retainForMinute(result)
        }

        val rankingOrder = StrategyPerformanceRanking.rankAll(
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
        val idByName = candidates.associate { it.option.name to it.option.id }
        val rankedIds = rankingOrder.mapNotNull { idByName[it.strategyName] }
        val fingerprints = allHistoricalFingerprints(context, pair, closedCandles, regime)
        val diversity = StrategyDiversityGuard.distinctOrderedIds(rankedIds, fingerprints)
        val universeSimilarityPairs = StrategyDiversityGuard.countSimilarPairs(
            AtlasAutoStrategyPool.allIds().take(MAX_DIVERSITY_CANDIDATES), fingerprints
        )
        val selectedId = diversity.retainedIds.firstOrNull()
        val selected = selectedId?.let { id ->
            candidates.firstOrNull { it.option.id == id }
        }
        val ranked = selected?.let { candidate ->
            rankingOrder.firstOrNull { it.strategyName == candidate.option.name }
        }

        val result = if (ranked == null || selected == null) {
            AtlasAutoSelectionResult(
                null, regime.label, 0, 0,
                "AUTO ADAPTIVE 100 لم يجد محركًا مؤهلاً بعد ترتيب الأداء وإزالة التشابه؛ لم تُصدر إشارة."
            )
        } else {
            if (minuteIntervalId != null && !pair.equals("غير محدد", ignoreCase = true)) {
                strategyOwnerLatch.commit(pair, minuteIntervalId, regime.name, selected.option.id)
                AtlasStrategyOwnerPersistence.write(context, pair, strategyOwnerLatch.currentState())
            }
            val targetNote = if (
                ranked.samples >= StrategyPerformanceRanking.MIN_DECISIVE_SAMPLES &&
                StrategyPerformanceRanking.hasConservativeTargetEvidence(ranked.wins, ranked.samples)
            ) {
                "الدليل الورقي المحافظ يدعم هدف 60% لهذه العينة."
            } else {
                "هدف 60% غير مثبت بعد بحد الثقة المحافظ؛ لا يُعرض كدقة مضمونة."
            }
            AtlasAutoSelectionResult(
                option = selected.option,
                marketRegime = regime.label,
                setupScore = selected.decision.strengthScore,
                historicalSamples = ranked.samples,
                explanation = "AUTO ADAPTIVE 100: السوق " + regime.label +
                    "؛ فُحصت " + candidateIds.size + " استراتيجية من العائلة المناسبة، واجتاز إعداد الشموع الحية " +
                    candidates.size + ". اختير محرك واحد: " + selected.option.name +
                    "؛ جودة الإعداد=" + ranked.setupScore + "/100؛ درجة الترتيب=" +
                    String.format(Locale.US, "%.1f", ranked.combinedScore) +
                    "/100؛ نتائج الزوج/السوق=" + ranked.samples +
                    " (فوز=" + ranked.wins + "/خسارة=" + ranked.losses + "). أُزيلت " +
                    diversity.suppressedBy.size +
                    " مرشحين متشابهين حُجبوا؛ أُجريت مقارنة زوجية على كتالوج المئة، ورُصدت " +
                    universeSimilarityPairs + " أزواج متشابهة عبر العائلات. " +
                    targetNote + " " + ranked.explanation + " " + state.liveDiagnostic +
                    " لا تدخل نتائج أي استراتيجية أخرى في اتجاه الإشارة."
            )
        }
        cachedKey = key
        cachedResult = result
        return retainForMinute(result)
    }
    private fun allHistoricalFingerprints(
        context: Context,
        pair: String,
        closedCandles: List<VisualCandle>,
        regime: AutoAdaptiveTenRegime
    ): Map<String, List<String?>> {
        val key = pair.trim().uppercase(Locale.ROOT) + "|" + regime.name + "|" +
            closedCandles.size + "|" + closedCandles.hashCode()
        if (key == fingerprintCacheKey) return fingerprintCache
        val ids = AtlasAutoStrategyPool.allIds().take(MAX_DIVERSITY_CANDIDATES)
        val built = linkedMapOf<String, List<String?>>()
        ids.forEach { id ->
            val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                context, id, pair, regime.name, 56
            )
            built[id] = historicalSignalFingerprint(id, closedCandles, minimum)
        }
        fingerprintCacheKey = key
        fingerprintCache = built
        return built
    }

    private fun closedSetupEligibleIds(
        context: Context,
        pair: String,
        closedCandles: List<VisualCandle>,
        regime: AutoAdaptiveTenRegime,
        candidateIds: List<String>,
        enabledIds: Set<String>,
        minuteIntervalId: Long?
    ): Set<String> {
        val cacheKey = buildString {
            append(pair.trim().uppercase(Locale.ROOT))
            append('|').append(minuteIntervalId ?: "NO_MINUTE")
            append('|').append(regime.name)
            append('|').append(closedCandles.hashCode())
            append('|').append(candidateIds.joinToString(","))
            append('|').append(enabledIds.sorted().joinToString(","))
        }
        if (cacheKey == closedSetupCacheKey) return closedSetupCacheIds

        val base = IndicatorEngine.waitDecision(
            "فحص إعدادات الاستراتيجيات المستقلة من الشموع المغلقة فقط.",
            closedCandles.size
        )
        val eligible = linkedSetOf<String>()
        for (id in candidateIds) {
            if (id !in enabledIds) continue
            val engine = IndependentStrategyCatalogue.byId(id) ?: continue
            if (closedCandles.size < engine.requiredCandles) continue
            val minimum = IndependentStrategyAdaptiveLearner.minimumScore(
                context, id, pair, regime.name, 56
            )
            val setup = engine.evaluateClosedSetup(closedCandles, base)
            if ((setup.signal == "UP" || setup.signal == "DOWN") &&
                setup.strengthScore >= minimum
            ) eligible += id
        }
        closedSetupCacheKey = cacheKey
        closedSetupCacheIds = eligible
        return eligible
    }

    private fun historicalSignalFingerprint(
        strategyId: String,
        closedCandles: List<VisualCandle>,
        minimumScore: Int
    ): List<String?> {
        val engine = IndependentStrategyCatalogue.byId(strategyId) ?: return emptyList()
        val history = closedCandles.takeLast(AtlasStrategyRouter.MAX_HISTORY_CANDLES)
        val firstTarget = (history.size - DIVERSITY_LOOKBACK).coerceAtLeast(0)
        val base = IndicatorEngine.waitDecision(
            "بصمة تاريخية للمقارنة بين الاستراتيجيات؛ لا تُستخدم كإشارة دخول.",
            history.size
        )
        return (firstTarget until history.size).map { targetIndex ->
            if (targetIndex < engine.requiredCandles) {
                null
            } else {
                val prefix = history.subList(0, targetIndex)
                val trigger = history[targetIndex]
                val decision = engine.evaluate(
                    prefix, trigger, base.copy(closedCandles = prefix.size),
                    minimumScore = minimumScore
                )
                decision.signal.takeIf { it == "UP" || it == "DOWN" }
            }
        }
    }

    private fun formingFingerprint(candle: VisualCandle?): String {
        if (candle == null) return "NO_FORMING"
        return listOf(
            candle.x.toString(),
            candle.open.toBits().toString(),
            candle.high.toBits().toString(),
            candle.low.toBits().toString(),
            candle.close.toBits().toString()
        ).joinToString(":")
    }

    @Synchronized
    fun reset() {
        cachedKey = ""
        cachedResult = null
        minuteSelectionLatch.reset()
        strategyOwnerLatch.reset()
        closedSetupCacheKey = ""
        closedSetupCacheIds = emptySet()
    }
}
