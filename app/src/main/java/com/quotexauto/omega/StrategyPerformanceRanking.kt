package com.quotexauto.omega

import android.content.Context
import android.os.SystemClock
import kotlin.math.sqrt

/**
 * Selects among already-qualified independent setups using conservative,
 * pair- and regime-specific paper evidence. It does not blend signals.
 *
 * Bayesian shrinkage weights pair/regime history by sample size during ranking.
 * The Wilson lower confidence bound is used separately to test whether an
 * 60% target is statistically supported; small samples are still ranked near
 * neutral rather than discarded or treated as conclusive evidence.
 */
object StrategyPerformanceRanking {
    const val MIN_DECISIVE_SAMPLES = 25
    const val TARGET_WIN_RATE_PERCENT = 60
    private const val TARGET_WILSON_LOWER_BOUND = 0.60
    private const val PRIOR_WINS = 2.0
    private const val PRIOR_LOSSES = 2.0
    private const val HISTORY_MATURITY_SAMPLES = 30.0
    private const val HISTORY_WEIGHT = 0.35
    private const val REFRESH_INTERVAL_MS = 30_000L
    private const val Z_95 = 1.96

    private data class Evidence(
        val samples: Int,
        val wins: Int,
        val losses: Int,
        val lowerBound: Double
    )

    @Volatile
    private var activePair: String = ""

    @Volatile
    private var evidenceByRegime: Map<String, Map<String, Evidence>> = emptyMap()

    @Volatile
    private var observationsByRegime: Map<String, Map<String, List<StrategyOutcomeObservation>>> = emptyMap()

    @Volatile
    private var lastRefreshElapsed: Long = Long.MIN_VALUE

    @Synchronized
    fun refresh(context: Context, pair: String) {
        val now = SystemClock.elapsedRealtime()
        if (pair == activePair && lastRefreshElapsed != Long.MIN_VALUE &&
            now - lastRefreshElapsed < REFRESH_INTERVAL_MS
        ) return

        val observations = PaperSignalJournal.readStrategyObservations(context, pair)
        val byRegime = observations
            .groupBy { canonicalMarketRegime(it.marketRegime) }
            .mapValues { (_, regimeRows) ->
                regimeRows.groupBy { it.strategyName }
                    .mapValues { (_, rows) -> rows.sortedBy { it.timestampMillis } }
            }
        val grouped = byRegime.mapValues { (_, strategies) ->
            strategies.mapValues { (_, rows) ->
                val wins = rows.count { it.outcome == "WIN" }
                Evidence(
                    samples = rows.size,
                    wins = wins,
                    losses = rows.size - wins,
                    lowerBound = wilsonLowerBound(wins, rows.size)
                )
            }
        }
        activePair = pair
        evidenceByRegime = grouped
        observationsByRegime = byRegime
        lastRefreshElapsed = now
    }

    /**
     * Ranks already-qualified engines. Current setup quality stays dominant;
     * pair/regime history is Bayesian-shrunk toward neutral until enough
     * independent resolved paper outcomes exist. No strategy signals are blended.
     */
    data class CandidateScore(
        val strategyName: String,
        val setupScore: Int
    )

    data class Selection(
        val strategyName: String,
        val setupScore: Int,
        val historyScore: Double,
        val combinedScore: Double,
        val samples: Int,
        val wins: Int,
        val losses: Int,
        val explanation: String,
        val calibratedWinRatePercent: Double? = null,
        val calibrationSamples: Int = 0,
        val driftDetected: Boolean = false,
        val driftDropPercent: Double = 0.0
    )

    /**
     * Ranks already-qualified independent engines. Current setup quality stays
     * dominant; pair/regime history is Bayesian-shrunk toward neutral until
     * evidence matures. It selects a name, never combines directional signals.
     */
    fun selectBest(
        candidates: List<CandidateScore>,
        marketRegime: String?,
        context: Context?,
        pair: String
    ): Selection? {
        if (candidates.isEmpty()) return null
        val usablePair = pair.isNotBlank() && !pair.equals("غير محدد", ignoreCase = true)
        if (context != null && usablePair) {
            refresh(context, pair)
        }
        val regimeKey = marketRegime?.let(::canonicalMarketRegime) ?: "UNCLASSIFIED"
        val regimeEvidence = if (usablePair && activePair == pair) {
            evidenceByRegime[regimeKey].orEmpty()
        } else emptyMap()

        val ranks = candidates.distinctBy { it.strategyName }.map { candidate ->
            val evidence = regimeEvidence[candidate.strategyName]
            val samples = evidence?.samples ?: 0
            val wins = evidence?.wins ?: 0
            val losses = evidence?.losses ?: 0
            val historical = if (evidence == null) 50.0 else historyScore(wins, samples)
            val setup = candidate.setupScore.coerceIn(0, 100)
            val observations = observationsByRegime[regimeKey]?.get(candidate.strategyName).orEmpty()
            val calibration = StrategyOutcomeResearch.calibrate(observations, setup)
            val drift = StrategyOutcomeResearch.assessDrift(observations)

            // Score-conditioned calibration is deliberately a secondary ranking input:
            // raw setup strength is not itself a win probability.
            val calibratedHistory = calibration?.let {
                historical * 0.75 + it.estimatedWinRate * 100.0 * 0.25
            } ?: historical
            val driftPenalty = if (drift.detected) 8.0 else 0.0
            val combined = (
                setup * (1.0 - HISTORY_WEIGHT) +
                    calibratedHistory * HISTORY_WEIGHT -
                    driftPenalty
                ).coerceIn(0.0, 100.0)

            val baseExplanation = when {
                samples == 0 -> "لا توجد نتائج محسومة لهذا المحرك في $pair / $regimeKey؛ الترجيح مبني على إعداد الشموع الحالي."
                else -> String.format(
                    java.util.Locale.US,
                    "الزوج=%s؛ الحالة=%s؛ النتائج=%d (فوز=%d/خسارة=%d)؛ السجل التاريخي المعدل=%.1f/100.",
                    pair, regimeKey, samples, wins, losses, historical
                )
            }
            val calibrationNote = calibration?.let {
                String.format(
                    java.util.Locale.US,
                    "؛ تقدير النجاح التاريخي المشروط بدرجة الإعداد %.1f%% من %d نتيجة قريبة (إجمالي السجل %d)، وليس ضماناً.",
                    it.estimatedWinRate * 100.0, it.localSamples, it.totalSamples
                )
            } ?: "؛ معايرة درجة الإعداد غير متاحة بعد لعدم كفاية النتائج المتشابهة."
            val driftNote = when {
                drift.detected -> String.format(
                    java.util.Locale.US,
                    "؛ إنذار تراجع: انخفض النجاح من %.1f%% إلى %.1f%% عبر نافذتين مستقلتين؛ خُفّض ترتيب المحرك مؤقتاً.",
                    drift.baselineWinRate * 100.0, drift.recentWinRate * 100.0
                )
                drift.baselineSamples > 0 -> "؛ مراقبة التراجع لم ترصد حتى الآن هبوطاً إحصائياً واضحاً."
                else -> "؛ مراقبة التراجع تنتظر عينة زمنية كافية."
            }

            Selection(
                strategyName = candidate.strategyName,
                setupScore = setup,
                historyScore = calibratedHistory,
                combinedScore = combined,
                samples = samples,
                wins = wins,
                losses = losses,
                explanation = baseExplanation + calibrationNote + driftNote,
                calibratedWinRatePercent = calibration?.estimatedWinRate?.times(100.0),
                calibrationSamples = calibration?.localSamples ?: 0,
                driftDetected = drift.detected,
                driftDropPercent = drift.dropPercent * 100.0
            )
        }
        // AUTO pauses a strategy only when enough pair/regime evidence puts
        // its Wilson 95% upper bound below the payout-specific break-even rate.
        // Manual selection is intentionally still available to gather fresh evidence.
        val configuredPayout = if (context != null && usablePair) {
            PaperSignalJournal.pairNetPayoutRatio(context, pair)
        } else null
        val eligibleRanks = ranks.filterNot { rank ->
            configuredPayout != null && isStatisticallyUnprofitable(
                rank.wins, rank.samples, configuredPayout
            )
        }
        return eligibleRanks.maxWithOrNull(
            compareBy<Selection> { it.combinedScore }
                .thenBy { it.setupScore }
                .thenBy { it.samples }
                .thenByDescending { it.strategyName }
        )
    }

    /**
     * Ranks each independent candidate separately. The caller can apply the
     * historical diversity guard to this ordered list before committing one owner.
     */
    fun rankAll(
        candidates: List<CandidateScore>,
        marketRegime: String?,
        context: Context?,
        pair: String
    ): List<Selection> {
        return candidates.distinctBy { it.strategyName }
            .mapNotNull { candidate ->
                selectBest(listOf(candidate), marketRegime, context, pair)
            }
            .sortedWith(
                compareByDescending<Selection> { it.combinedScore }
                    .thenByDescending { it.setupScore }
                    .thenByDescending { it.samples }
                    .thenBy { it.strategyName }
            )
    }

    fun select(
        candidates: List<StandaloneM1Strategy>,
        marketRegime: String?,
        closedCandles: List<VisualCandle> = emptyList(),
        context: Context? = null,
        pair: String = ""
    ): StandaloneM1Strategy? {
        if (candidates.isEmpty()) return null
        val scores = if (closedCandles.isEmpty()) {
            candidates.map { CandidateScore(it.name, 50) }
        } else {
            val base = IndicatorEngine.waitDecision(
                "تقييم جودة الإعداد قبل اختيار المحرك", closedCandles.size
            )
            candidates.map { engine ->
                CandidateScore(
                    engine.name,
                    engine.evaluateClosedSetup(closedCandles, base).strengthScore
                )
            }
        }
        val selected = selectBest(scores, marketRegime, context, pair)?.strategyName
        return candidates.firstOrNull { it.name == selected }
    }

    /** Posterior win rate with a 2W/2L prior and a sample-size reliability shrink. */
    internal fun historyScore(wins: Int, samples: Int): Double {
        if (samples <= 0 || wins !in 0..samples) return 50.0
        val posterior = (wins + PRIOR_WINS) /
            (samples + PRIOR_WINS + PRIOR_LOSSES)
        val reliability = samples / (samples + HISTORY_MATURITY_SAMPLES)
        return (50.0 + (posterior - 0.5) * 100.0 * reliability).coerceIn(0.0, 100.0)
    }

    internal fun canonicalMarketRegime(value: String): String {
        val key = value.trim().uppercase(java.util.Locale.ROOT)
        return when {
            key.contains("FALSE_BREAKOUT") || key.contains("اختراق كاذب") -> "REVERSAL"
            key.contains("TRUE_BREAKOUT") || key.contains("اختراق حقيقي") -> "BREAKOUT"
            key.contains("COMPRESSION") || key.contains("انكماش") -> "COMPRESSION"
            key.contains("LOW_VOLATILITY") || key.contains("تذبذب ضعيف") -> "LOW_VOLATILITY"
            key.contains("ABNORMAL_VOLATILITY") || key.contains("تقلب غير طبيعي") -> "HIGH_VOLATILITY"
            key.contains("TREND") || key.contains("اتجاه") -> "TREND"
            key.contains("RANGE") || key.contains("عرضي") -> "RANGE"
            key.contains("REVERSAL") || key.contains("انعكاس") -> "REVERSAL"
            key.contains("BREAKOUT") || key.contains("اختراق") -> "BREAKOUT"
            key.contains("MOMENTUM") || key.contains("زخم") -> "MOMENTUM"
            key.contains("HIGH_VOLATILITY") || key.contains("تذبذب مرتفع") -> "HIGH_VOLATILITY"
            key.contains("TRANSITIONAL") || key.contains("انتقالي") -> "TRANSITIONAL"
            else -> "UNCLASSIFIED"
        }
    }
    fun selectionNote(strategyName: String, marketRegime: String?): String {
        val metric = marketRegime?.let {
            evidenceByRegime[canonicalMarketRegime(it)]?.get(strategyName)
        } ?: return "لا توجد نتائج ورقية لهذا المحرك في الزوج وحالة السوق الحاليين؛ اعتمد AUTO على جودة الإعداد الحالي وسجلّه التاريخي غير كافٍ بعد."
        val targetNote = if (hasConservativeTargetEvidence(metric.wins, metric.samples)) {
            "الحد الأدنى المحافظ 95% يدعم بلوغ هدف " + TARGET_WIN_RATE_PERCENT + "% في هذه العينة الورقية."
        } else {
            "لم يثبت هدف " + TARGET_WIN_RATE_PERCENT + "% بعد وفق الحد الأدنى المحافظ 95%."
        }
        return String.format(
            java.util.Locale.US,
            "سجل الزوج/السوق: %d نتيجة حاسمة؛ نجاح %.1f%%؛ Wilson 95%% = %.1f%%؛ وزن السجل محدود بحجم العينة. %s",
            metric.samples,
            metric.wins * 100.0 / metric.samples,
            metric.lowerBound * 100.0,
            targetNote
        )
    }

    internal fun hasConservativeTargetEvidence(wins: Int, samples: Int): Boolean =
        samples >= MIN_DECISIVE_SAMPLES &&
            wilsonLowerBound(wins, samples) >= TARGET_WILSON_LOWER_BOUND

    internal const val MIN_PAUSE_SAMPLES = 50

    /** Pause AUTO use only when evidence is statistically below payout break-even. */
    internal fun isStatisticallyUnprofitable(
        wins: Int,
        samples: Int,
        netPayoutRatio: Double
    ): Boolean {
        if (samples < MIN_PAUSE_SAMPLES || wins !in 0..samples ||
            !netPayoutRatio.isFinite() || netPayoutRatio < 0.0
        ) return false
        val breakEvenWinRate = 1.0 / (1.0 + netPayoutRatio)
        return wilsonUpperBound(wins, samples) < breakEvenWinRate
    }

    internal fun wilsonUpperBound(wins: Int, samples: Int): Double {
        if (samples <= 0 || wins !in 0..samples) return 1.0
        val n = samples.toDouble()
        val p = wins / n
        val z2 = Z_95 * Z_95
        val denominator = 1.0 + z2 / n
        val center = p + z2 / (2.0 * n)
        val margin = Z_95 * sqrt((p * (1.0 - p) / n) + z2 / (4.0 * n * n))
        return ((center + margin) / denominator).coerceIn(0.0, 1.0)
    }

    internal fun wilsonLowerBound(wins: Int, samples: Int): Double {
        if (samples <= 0 || wins !in 0..samples) return 0.0
        val n = samples.toDouble()
        val p = wins / n
        val z2 = Z_95 * Z_95
        val denominator = 1.0 + z2 / n
        val center = p + z2 / (2.0 * n)
        val margin = Z_95 * sqrt((p * (1.0 - p) / n) + z2 / (4.0 * n * n))
        return ((center - margin) / denominator).coerceIn(0.0, 1.0)
    }
}
