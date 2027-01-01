package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyOutcomeResearchTest {
    private fun sample(
        index: Int,
        score: Int,
        outcome: String
    ) = StrategyOutcomeObservation(
        strategyName = "TestEngine",
        marketRegime = "TREND",
        setupScore = score,
        outcome = outcome,
        timestampMillis = index.toLong()
    )

    @Test
    fun calibrationRequiresEnoughPairRegimeAndNearbyScoreEvidence() {
        val observations = (0 until 50).map { index ->
            sample(index, 78 + (index % 5), if (index < 40) "WIN" else "LOSS")
        }
        val calibrated = StrategyOutcomeResearch.calibrate(observations, 80)
        assertNotNull(calibrated)
        assertEquals(50, calibrated!!.totalSamples)
        assertEquals(50, calibrated.localSamples)
        assertTrue(calibrated.estimatedWinRate > 0.70)
        assertTrue(calibrated.wilsonLowerBound < calibrated.estimatedWinRate)
        assertTrue(calibrated.wilsonUpperBound > calibrated.estimatedWinRate)
    }

    @Test
    fun calibrationIsNotInventedForUnrepresentedSetupScores() {
        val observations = (0 until 50).map { index ->
            sample(index, 25, if (index % 2 == 0) "WIN" else "LOSS")
        }
        assertNull(StrategyOutcomeResearch.calibrate(observations, 90))
        assertNull(StrategyOutcomeResearch.calibrate(observations.take(25), 25))
    }

    @Test
    fun driftMonitorDetectsMaterialAndStatisticallySeparatedPerformanceDrop() {
        val baseline = (0 until 40).map { index ->
            sample(index, 70, if (index < 32) "WIN" else "LOSS")
        }
        val recent = (40 until 60).map { index ->
            sample(index, 70, if (index < 43) "WIN" else "LOSS")
        }
        val assessment = StrategyOutcomeResearch.assessDrift(baseline + recent)
        assertTrue(assessment.detected)
        assertTrue(assessment.dropPercent >= 0.12)
        assertTrue(assessment.baselineLowerBound > assessment.recentUpperBound)
    }

    @Test
    fun driftMonitorDoesNotEscalateSmallOrStableSamples() {
        val small = (0 until 30).map { index ->
            sample(index, 65, if (index % 2 == 0) "WIN" else "LOSS")
        }
        val stable = (0 until 60).map { index ->
            sample(index, 65, if (index % 2 == 0) "WIN" else "LOSS")
        }
        assertTrue(!StrategyOutcomeResearch.assessDrift(small).detected)
        assertTrue(!StrategyOutcomeResearch.assessDrift(stable).detected)
    }
}
