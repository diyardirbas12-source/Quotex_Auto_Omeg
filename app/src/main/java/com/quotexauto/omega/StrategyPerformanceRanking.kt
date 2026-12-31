package com.quotexauto.omega

import android.content.Context
import android.os.SystemClock
import kotlin.math.sqrt

/**
 * Selects among already-qualified independent setups using conservative,
 * pair- and regime-specific paper evidence. It does not blend signals.
 *
 * The Wilson lower confidence bound is used instead of raw win rate. Engines
 * without at least MIN_DECISIVE_SAMPLES are deliberately not ranked as winners.
 */
object StrategyPerformanceRanking {
    const val MIN_DECISIVE_SAMPLES = 25
    const val TARGET_WIN_RATE_PERCENT = 80
    private const val TARGET_WILSON_LOWER_BOUND = 0.80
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
    private var lastRefreshElapsed: Long = Long.MIN_VALUE

    @Synchronized
    fun refresh(context: Context, pair: String) {
        val now = SystemClock.elapsedRealtime()
        if (pair == activePair && lastRefreshElapsed != Long.MIN_VALUE &&
            now - lastRefreshElapsed < REFRESH_INTERVAL_MS
        ) return

        val grouped = PaperSignalJournal.readStrategyPerformance(context, pair)
            .filter { it.decisiveSamples >= MIN_DECISIVE_SAMPLES }
            .groupBy { it.marketRegime }
            .mapValues { (_, rows) ->
                rows.associate { row ->
                    row.strategyName to Evidence(
                        samples = row.decisiveSamples,
                        wins = row.wins,
                        losses = row.losses,
                        lowerBound = wilsonLowerBound(row.wins, row.decisiveSamples)
                    )
                }
            }
        activePair = pair
        evidenceByRegime = grouped
        lastRefreshElapsed = now
    }

    fun select(
        candidates: List<StandaloneM1Strategy>,
        marketRegime: String?
    ): StandaloneM1Strategy? {
        if (candidates.isEmpty()) return null
        val regimeEvidence = marketRegime?.let { evidenceByRegime[it] }.orEmpty()
        val comparable = candidates.mapNotNull { candidate ->
            regimeEvidence[candidate.name]?.let { candidate to it }
        }
        // Do not prefer an engine with data over an unmeasured competitor. A
        // meaningful ranking requires a minimum sample for every live candidate.
        if (comparable.size != candidates.size) return candidates.first()
        return comparable.maxByOrNull { it.second.lowerBound }?.first ?: candidates.first()
    }

    fun selectionNote(strategyName: String, marketRegime: String?): String {
        val metric = marketRegime?.let { evidenceByRegime[it]?.get(strategyName) }
            ?: return "لا توجد عينة ورقية كافية للزوج/حالة السوق؛ هدف النجاح " +
                TARGET_WIN_RATE_PERCENT + "% غير مثبت بعد، والاختيار مبني على إعداد مؤهل لا على نسبة نجاح مفترضة."
        val targetNote = if (hasConservativeEightyPercentEvidence(metric.wins, metric.samples)) {
            "الحد الأدنى المحافظ 95% يدعم بلوغ هدف " + TARGET_WIN_RATE_PERCENT + "% في هذه العينة الورقية."
        } else {
            "لم يثبت هدف " + TARGET_WIN_RATE_PERCENT + "% بعد وفق الحد الأدنى المحافظ 95%."
        }
        return String.format(
            java.util.Locale.US,
            "سجل ورقي لهذا الأصل وحالة السوق: %d نتيجة حاسمة، %.1f%% نجاح؛ حد Wilson الأدنى 95%% = %.1f%%. %s",
            metric.samples,
            metric.wins * 100.0 / metric.samples,
            metric.lowerBound * 100.0,
            targetNote
        )
    }

    internal fun hasConservativeEightyPercentEvidence(wins: Int, samples: Int): Boolean =
        samples >= MIN_DECISIVE_SAMPLES &&
            wilsonLowerBound(wins, samples) >= TARGET_WILSON_LOWER_BOUND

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
