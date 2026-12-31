package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IndependentStrategyAdaptiveLearnerTest {
    @Test
    fun doesNotAdaptBeforeTwentyDecisiveOutcomes() {
        assertEquals(56, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(12, 7, 56))
        assertEquals(60, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(10, 9, 60))
    }

    @Test
    fun poorResultsTightenOnlyTheSuppliedStrategyThreshold() {
        assertEquals(65, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(8, 12, 56))
        assertEquals(69, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(8, 12, 60))
    }

    @Test
    fun strongResultsEaseTheThresholdOnlyAfterEvidenceMatures() {
        assertEquals(54, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(18, 2, 56))
        assertEquals(51, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(24, 6, 56))
    }

    @Test
    fun recentLossStreakAddsSafetyMarginEvenWhenOverallHistoryLooksGood() {
        val fourLosses = "W".repeat(16) + "L".repeat(4)
        val fiveLosses = "W".repeat(15) + "L".repeat(5)
        assertEquals(56, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(fourLosses, 56))
        assertEquals(58, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(fiveLosses, 56))
    }

    @Test
    fun thresholdNeverLeavesItsSafeBounds() {
        assertEquals(50, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(100, 0, 0))
        assertEquals(90, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(0, 100, 100))
    }

    @Test
    fun calibratedThresholdIsMonotonicWithIncreasingLossPressure() {
        val strong = IndependentStrategyAdaptiveLearner.calibratedMinimumScore(24, 6, 56)
        val neutral = IndependentStrategyAdaptiveLearner.calibratedMinimumScore(15, 15, 56)
        val weak = IndependentStrategyAdaptiveLearner.calibratedMinimumScore(8, 22, 56)
        assertTrue(strong < neutral)
        assertTrue(neutral < weak)
    }
}
