package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * One resolved paper outcome belonging to one verified asset pair, independent strategy,
 * market regime and original setup-strength score.
 */
data class StrategyOutcomeObservation(
    val strategyName: String,
    val marketRegime: String,
    val setupScore: Int,
    val outcome: String,
    val timestampMillis: Long
)

data class StrategyScoreCalibration(
    /** Beta-smoothed historical win-rate estimate for signals near the requested setup score. */
    val estimatedWinRate: Double,
    val localSamples: Int,
    val totalSamples: Int,
    val wins: Int,
    val wilsonLowerBound: Double,
    val wilsonUpperBound: Double
)

data class StrategyDriftAssessment(
    val detected: Boolean,
    val baselineSamples: Int,
    val recentSamples: Int,
    val baselineWinRate: Double,
    val recentWinRate: Double,
    val baselineLowerBound: Double,
    val recentUpperBound: Double,
    val dropPercent: Double
)

/**
 * Research-only calibration and drift diagnostics.
 *
 * Inputs are mature, decisive paper outcomes for the same pair/strategy/regime.
 * The result never reverses a signal; it only adjusts AUTO ranking conservatively.
 */
object StrategyOutcomeResearch {
    private const val MIN_CALIBRATION_TOTAL = 40
    private const val MIN_CALIBRATION_LOCAL = 10
    private const val SCORE_NEIGHBORHOOD = 15
    private const val CALIBRATION_PRIOR_WINS = 2.0
    private const val CALIBRATION_PRIOR_LOSSES = 2.0
    private const val BASELINE_WINDOW = 40
    private const val RECENT_WINDOW = 20
    private const val MIN_BASELINE = 25
    private const val MIN_RECENT = 15
    private const val MIN_DRIFT_DROP = 0.12
    private const val Z_95 = 1.96

    fun calibrate(
        observations: List<StrategyOutcomeObservation>,
        setupScore: Int
    ): StrategyScoreCalibration? {
        if (setupScore !in 0..100) return null
        val valid = observations.filter {
            it.setupScore in 0..100 && it.outcome in setOf("WIN", "LOSS")
        }
        if (valid.size < MIN_CALIBRATION_TOTAL) return null

        val local = valid.filter { abs(it.setupScore - setupScore) <= SCORE_NEIGHBORHOOD }
        if (local.size < MIN_CALIBRATION_LOCAL) return null
        val wins = local.count { it.outcome == "WIN" }
        val n = local.size
        val posteriorRate = (wins + CALIBRATION_PRIOR_WINS) /
            (n + CALIBRATION_PRIOR_WINS + CALIBRATION_PRIOR_LOSSES)
        return StrategyScoreCalibration(
            estimatedWinRate = posteriorRate.coerceIn(0.01, 0.99),
            localSamples = n,
            totalSamples = valid.size,
            wins = wins,
            wilsonLowerBound = wilsonBound(wins, n, lower = true),
            wilsonUpperBound = wilsonBound(wins, n, lower = false)
        )
    }

    /**
     * Compares a recent, non-overlapping outcome window with the preceding baseline.
     * An alert requires both a material drop and non-overlapping conservative confidence
     * bounds; a short losing streak alone is not treated as structural drift.
     */
    fun assessDrift(
        observations: List<StrategyOutcomeObservation>
    ): StrategyDriftAssessment {
        val ordered = observations
            .filter { it.outcome == "WIN" || it.outcome == "LOSS" }
            .sortedBy { it.timestampMillis }
        val recent = ordered.takeLast(RECENT_WINDOW)
        val baseline = ordered.dropLast(RECENT_WINDOW).takeLast(BASELINE_WINDOW)
        val baselineWins = baseline.count { it.outcome == "WIN" }
        val recentWins = recent.count { it.outcome == "WIN" }
        val baselineRate = if (baseline.isEmpty()) 0.0 else baselineWins.toDouble() / baseline.size
        val recentRate = if (recent.isEmpty()) 0.0 else recentWins.toDouble() / recent.size
        val baselineLower = wilsonBound(baselineWins, baseline.size, lower = true)
        val recentUpper = wilsonBound(recentWins, recent.size, lower = false)
        val drop = (baselineRate - recentRate).coerceAtLeast(0.0)
        val enoughEvidence = baseline.size >= MIN_BASELINE && recent.size >= MIN_RECENT
        val detected = enoughEvidence && drop >= MIN_DRIFT_DROP &&
            baselineLower > recentUpper
        return StrategyDriftAssessment(
            detected = detected,
            baselineSamples = baseline.size,
            recentSamples = recent.size,
            baselineWinRate = baselineRate,
            recentWinRate = recentRate,
            baselineLowerBound = baselineLower,
            recentUpperBound = recentUpper,
            dropPercent = drop
        )
    }

    private fun wilsonBound(wins: Int, samples: Int, lower: Boolean): Double {
        if (samples <= 0 || wins !in 0..samples) return if (lower) 0.0 else 1.0
        val n = samples.toDouble()
        val p = wins / n
        val z2 = Z_95 * Z_95
        val denominator = 1.0 + z2 / n
        val center = p + z2 / (2.0 * n)
        val margin = Z_95 * sqrt((p * (1.0 - p) / n) + z2 / (4.0 * n * n))
        return ((center + if (lower) -margin else margin) / denominator).coerceIn(0.0, 1.0)
    }
}
