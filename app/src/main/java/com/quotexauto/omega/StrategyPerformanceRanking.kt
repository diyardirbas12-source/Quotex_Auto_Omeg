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
            .groupBy { canonicalMarketRegime(it.marketRegime) }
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
        marketRegime: String?,
        closedCandles: List<VisualCandle> = emptyList()
    ): StandaloneM1Strategy? {
        if (candidates.isEmpty()) return null
        val regimeEvidence = marketRegime?.let {
            evidenceByRegime[canonicalMarketRegime(it)]
        }.orEmpty()
        val comparable = candidates.mapNotNull { candidate ->
            regimeEvidence[candidate.name]?.let { candidate to it }
        }
        // Use outcome evidence only when every eligible engine has enough
        // comparable samples. Otherwise choose the best current closed setup
        // score rather than silently selecting the first catalogue entry.
        if (comparable.size == candidates.size) {
            return comparable.maxWithOrNull(
                compareBy<Pair<StandaloneM1Strategy, Evidence>> { it.second.lowerBound }
                    .thenBy { it.second.samples }
            )?.first ?: candidates.first()
        }
        if (closedCandles.isEmpty()) return candidates.first()
        val base = IndicatorEngine.waitDecision("تقييم جودة الإعداد قبل اختيار المحرك", closedCandles.size)
        return candidates.map { engine ->
            engine to engine.evaluateClosedSetup(closedCandles, base).strengthScore
        }.sortedWith(
            compareByDescending<Pair<StandaloneM1Strategy, Int>> { it.second }
                .thenBy { it.first.id }
        ).firstOrNull()?.first ?: candidates.first()
    }

    internal fun canonicalMarketRegime(value: String): String {
        val key = value.trim().uppercase(java.util.Locale.ROOT)
        return when {
            key.contains("TREND") || key.contains("اتجاه") -> "TREND"
            key.contains("RANGE") || key.contains("عرضي") -> "RANGE"
            key.contains("BREAKOUT") || key.contains("اختراق") -> "BREAKOUT"
            key.contains("REVERSAL") || key.contains("انعكاس") -> "REVERSAL"
            key.contains("MOMENTUM") || key.contains("زخم") -> "MOMENTUM"
            key.contains("HIGH_VOLATILITY") || key.contains("تذبذب مرتفع") -> "HIGH_VOLATILITY"
            key.contains("TRANSITIONAL") || key.contains("انتقالي") -> "TRANSITIONAL"
            else -> "UNCLASSIFIED"
        }
    }

    fun selectionNote(strategyName: String, marketRegime: String?): String {
        val metric = marketRegime?.let {
            evidenceByRegime[canonicalMarketRegime(it)]?.get(strategyName)
        }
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
