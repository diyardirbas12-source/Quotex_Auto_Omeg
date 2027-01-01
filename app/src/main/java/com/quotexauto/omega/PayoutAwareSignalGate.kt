package com.quotexauto.omega

import android.content.Context
import java.util.Locale

data class PayoutAdmissionAssessment(
    val allowed: Boolean,
    val breakEvenPercent: Int?,
    val samples: Int,
    val reason: String
)

/** Uses configured net payout and conservative pair/regime-specific historical evidence. */
object PayoutAwareSignalGate {
    private val cache = linkedMapOf<String, Pair<Long, PayoutAdmissionAssessment>>()
    private const val CACHE_TTL_MS = 15_000L

    @Synchronized
    fun evaluate(
        context: Context,
        pair: String,
        strategyName: String,
        marketRegime: String? = null
    ): PayoutAdmissionAssessment {
        val regimeKey = marketRegime?.let(StrategyPerformanceRanking::canonicalMarketRegime)
        val payout = PaperSignalJournal.pairNetPayoutRatio(context, pair)
        // Payout is part of the cache identity: changing the user's observed payout
        // must immediately invalidate the prior admission assessment.
        val key = pair.trim().uppercase(Locale.ROOT) + "|" + strategyName + "|" +
            regimeKey.orEmpty() + "|" + (payout?.toString() ?: "UNKNOWN")
        val now = System.currentTimeMillis()
        cache[key]?.takeIf { now - it.first < CACHE_TTL_MS }?.let { return it.second }
        if (payout == null) {
            val unknown = PayoutAdmissionAssessment(
                true, null, 0, "نسبة العائد الصافي غير محددة؛ لم يُطبّق حجب إحصائي للعائد."
            )
            cache[key] = now to unknown
            return unknown
        }
        val rows = PaperSignalJournal.readStrategyPerformance(context, pair).filter { row ->
            row.strategyName == strategyName &&
                (regimeKey == null ||
                    StrategyPerformanceRanking.canonicalMarketRegime(row.marketRegime) == regimeKey)
        }
        val wins = rows.sumOf { it.wins }
        val samples = rows.sumOf { it.decisiveSamples }
        val breakEven = breakEvenPercent(payout)
        val blocked = samples >= StrategyPerformanceRanking.MIN_PAUSE_SAMPLES &&
            StrategyPerformanceRanking.isStatisticallyUnprofitable(wins, samples, payout)
        val assessment = PayoutAdmissionAssessment(
            allowed = !blocked,
            breakEvenPercent = breakEven,
            samples = samples,
            reason = if (blocked) {
                "أوقف المحرك: حد الثقة الإحصائي لأدائه أقل من نقطة التعادل لعائد " +
                    (payout * 100.0).toInt() + "% بعد " + samples + " نتيجة في هذه الحالة السوقية."
            } else {
                "عائد الزوج " + (payout * 100.0).toInt() + "%؛ نقطة التعادل " +
                    breakEven + "%؛ العينة الحاسمة للحالة السوقية " + samples + "."
            }
        )
        cache[key] = now to assessment
        while (cache.size > 64) cache.remove(cache.keys.first())
        return assessment
    }

    internal fun breakEvenPercent(netPayoutRatio: Double): Int {
        require(netPayoutRatio.isFinite() && netPayoutRatio >= 0.0)
        // Round up: the displayed integer must never understate the exact break-even rate.
        return kotlin.math.ceil(100.0 / (1.0 + netPayoutRatio)).toInt().coerceIn(0, 100)
    }

    internal fun evaluateEvidence(wins: Int, samples: Int, payout: Double): Boolean {
        if (!payout.isFinite() || payout < 0.0) return true
        return samples < StrategyPerformanceRanking.MIN_PAUSE_SAMPLES ||
            !StrategyPerformanceRanking.isStatisticallyUnprofitable(wins, samples, payout)
    }
}
