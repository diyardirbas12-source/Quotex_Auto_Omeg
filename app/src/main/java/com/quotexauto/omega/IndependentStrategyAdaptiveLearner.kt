package com.quotexauto.omega

import android.content.Context
import java.util.Locale
import kotlin.math.sqrt

data class IndependentStrategyLearningStats(
    val samples: Int,
    val wins: Int,
    val losses: Int,
    val minimumScore: Int
)

/**
 * Adaptive signal-frequency controller, isolated by strategy + pair + regime.
 *
 * It expands signal frequency only after a sufficiently large, positive paper
 * sample. Weak results tighten the score threshold; a recent losing streak adds
 * a temporary safety margin. Only matured, decisive outcomes are used.
 */
object IndependentStrategyAdaptiveLearner {
    const val MIN_SAMPLES = 20
    const val WINDOW_SIZE = 50
    private const val PREFS = "q_atlas_independent_strategy_learning"
    private const val BASE_MINIMUM = 50
    private const val MAXIMUM_SCORE = 90
    private const val PRIOR_WINS = 2.0
    private const val PRIOR_LOSSES = 2.0
    private const val Z_95 = 1.96

    private fun key(strategyId: String, pair: String, regime: String): String =
        "outcomes_" + strategyId.trim().uppercase(Locale.ROOT) + "_" +
            AssetDataKey.of(pair) + "_" +
            StrategyPerformanceRanking.canonicalMarketRegime(regime)

    fun recordOutcome(
        context: Context,
        strategyId: String,
        pair: String,
        marketRegime: String,
        outcome: String
    ) {
        if (strategyId.isBlank() || pair.isBlank() ||
            pair.equals("غير محدد", ignoreCase = true) ||
            outcome !in setOf("WIN", "LOSS")
        ) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val storageKey = key(strategyId, pair, marketRegime)
        val previous = prefs.getString(storageKey, "").orEmpty()
        val updated = (previous + if (outcome == "WIN") "W" else "L").takeLast(WINDOW_SIZE)
        prefs.edit().putString(storageKey, updated).apply()
    }

    fun minimumScore(
        context: Context,
        strategyId: String,
        pair: String,
        marketRegime: String,
        baseMinimum: Int = 56
    ): Int {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(key(strategyId, pair, marketRegime), "").orEmpty()
        return calibratedMinimumScore(raw, baseMinimum)
    }

    fun stats(
        context: Context,
        strategyId: String,
        pair: String,
        marketRegime: String,
        baseMinimum: Int = 56
    ): IndependentStrategyLearningStats {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key(strategyId, pair, marketRegime), "").orEmpty()
        val wins = raw.count { it == 'W' }
        val losses = raw.count { it == 'L' }
        return IndependentStrategyLearningStats(
            samples = wins + losses,
            wins = wins,
            losses = losses,
            minimumScore = calibratedMinimumScore(raw, baseMinimum)
        )
    }

    /**
     * A 2W/2L prior prevents a short streak from being treated as proof.
     * Threshold easing is deliberately smaller than tightening:
     * strong evidence can open the gate by at most five points, while weak
     * evidence can tighten it by ten points before the loss-streak penalty.
     */
    internal fun calibratedMinimumScore(wins: Int, losses: Int, baseMinimum: Int): Int {
        val base = baseMinimum.coerceIn(BASE_MINIMUM, MAXIMUM_SCORE)
        if (wins < 0 || losses < 0) return base
        val samples = wins + losses
        if (samples < MIN_SAMPLES) return base

        val posteriorRate = (wins + PRIOR_WINS) /
            (samples + PRIOR_WINS + PRIOR_LOSSES)
        val lower = wilsonBound(wins, samples, lower = true)
        val upper = wilsonBound(wins, samples, lower = false)
        val adjustment = when {
            samples >= 30 && upper < 0.52 -> 10
            posteriorRate < 0.42 -> 9
            posteriorRate < 0.47 -> 7
            posteriorRate < 0.52 -> 4
            posteriorRate < 0.56 -> 2
            samples >= 30 && lower >= 0.58 -> -5
            samples >= 25 && lower >= 0.53 -> -3
            posteriorRate >= 0.68 -> -2
            else -> 0
        }
        return (base + adjustment).coerceIn(BASE_MINIMUM, MAXIMUM_SCORE)
    }

    /** Applies a modest extra penalty for four or more consecutive recent losses. */
    internal fun calibratedMinimumScore(history: String, baseMinimum: Int): Int {
        val recent = history.filter { it == 'W' || it == 'L' }.takeLast(WINDOW_SIZE)
        val wins = recent.count { it == 'W' }
        val losses = recent.count { it == 'L' }
        val calibrated = calibratedMinimumScore(wins, losses, baseMinimum)
        val trailingLosses = recent.takeLastWhile { it == 'L' }.length
        val streakPenalty = when {
            trailingLosses >= 5 -> 4
            trailingLosses == 4 -> 2
            else -> 0
        }
        return (calibrated + streakPenalty).coerceIn(BASE_MINIMUM, MAXIMUM_SCORE)
    }

    private fun wilsonBound(wins: Int, samples: Int, lower: Boolean): Double {
        if (samples <= 0 || wins !in 0..samples) return if (lower) 0.0 else 1.0
        val n = samples.toDouble()
        val p = wins / n
        val z2 = Z_95 * Z_95
        val denominator = 1.0 + z2 / n
        val center = p + z2 / (2.0 * n)
        val margin = Z_95 * sqrt((p * (1.0 - p) / n) + z2 / (4.0 * n * n))
        val bound = center + (if (lower) -margin else margin)
        return (bound / denominator).coerceIn(0.0, 1.0)
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }
}
