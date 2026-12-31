package com.quotexauto.omega

/**
 * Outcome statistics from resolved, screen-observed paper signals.
 * EV is only calculated when the user has entered the observed net payout ratio.
 */
data class PaperStrategyOutcomeMetrics(
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
    val maximumLosingStreak: Int = 0,
    val decisiveSamples: Int = 0,
    val winRatePercent: Double? = null,
    val realizedNetUnits: Double? = null,
    val expectedValuePerStake: Double? = null,
    val netPayoutRatio: Double? = null
)

/**
 * For one unit risked: EV = P(win) * net payout - P(loss).
 * Draws are excluded from the decisive-trade denominator.
 */
object PaperPerformanceCalculator {
    fun calculate(
        outcomes: List<String>,
        netPayoutRatio: Double?
    ): PaperStrategyOutcomeMetrics {
        val valid = outcomes.filter { it == "WIN" || it == "LOSS" || it == "DRAW" }
        val wins = valid.count { it == "WIN" }
        val losses = valid.count { it == "LOSS" }
        val draws = valid.count { it == "DRAW" }
        var currentLossStreak = 0
        var maximumLossStreak = 0
        valid.forEach { outcome ->
            if (outcome == "LOSS") {
                currentLossStreak++
                if (currentLossStreak > maximumLossStreak) {
                    maximumLossStreak = currentLossStreak
                }
            } else {
                currentLossStreak = 0
            }
        }
        val decisive = wins + losses
        val safePayout = netPayoutRatio?.takeIf { it.isFinite() && it in 0.0..5.0 }
        val realizedNet = safePayout?.let { wins * it - losses.toDouble() }
        val expectedValue = if (decisive > 0 && realizedNet != null) {
            realizedNet / decisive
        } else null
        return PaperStrategyOutcomeMetrics(
            wins = wins,
            losses = losses,
            draws = draws,
            maximumLosingStreak = maximumLossStreak,
            decisiveSamples = decisive,
            winRatePercent = if (decisive > 0) wins * 100.0 / decisive else null,
            realizedNetUnits = realizedNet,
            expectedValuePerStake = expectedValue,
            netPayoutRatio = safePayout
        )
    }
}
