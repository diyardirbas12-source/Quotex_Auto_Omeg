package com.quotexauto.omega

import android.content.Context
import java.util.Locale

data class IndependentStrategyLearningStats(
    val samples: Int,
    val wins: Int,
    val losses: Int,
    val minimumScore: Int
)

/**
 * Independent, bounded threshold calibration for each strategy + pair + regime.
 * Only matured, decisive paper outcomes are recorded. No model or strategy
 * receives outcomes belonging to another engine, asset, or market regime.
 */
object IndependentStrategyAdaptiveLearner {
    const val MIN_SAMPLES = 20
    const val WINDOW_SIZE = 50
    private const val PREFS = "q_atlas_independent_strategy_learning"
    private const val BASE_MINIMUM = 50
    private const val MAX_MINIMUM = 90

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
        val wins = raw.count { it == 'W' }
        val losses = raw.count { it == 'L' }
        return calibratedMinimumScore(wins, losses, baseMinimum)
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
            minimumScore = calibratedMinimumScore(wins, losses, baseMinimum)
        )
    }

    internal fun calibratedMinimumScore(wins: Int, losses: Int, baseMinimum: Int): Int {
        val base = baseMinimum.coerceIn(BASE_MINIMUM, MAX_MINIMUM)
        val samples = wins + losses
        if (wins < 0 || losses < 0 || samples < MIN_SAMPLES) return base
        val rate = wins.toDouble() / samples
        val adjustment = when {
            rate < 0.45 -> 6
            rate < 0.50 -> 3
            rate >= 0.68 -> -2
            else -> 0
        }
        return (base + adjustment).coerceIn(BASE_MINIMUM, MAX_MINIMUM)
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }
}
