package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Test

class IndependentStrategyAdaptiveLearnerTest {
    @Test
    fun doesNotAdaptBeforeTwentyDecisiveOutcomes() {
        assertEquals(56, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(12, 7, 56))
        assertEquals(60, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(10, 9, 60))
    }

    @Test
    fun poorResultsTightenOnlyTheSuppliedStrategyThreshold() {
        assertEquals(62, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(8, 12, 56))
        assertEquals(66, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(8, 12, 60))
    }

    @Test
    fun consistentlyStrongResultsEaseTheThresholdByAtMostTwoPoints() {
        assertEquals(54, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(18, 2, 56))
        assertEquals(58, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(18, 2, 60))
    }

    @Test
    fun thresholdNeverLeavesItsSafeBounds() {
        assertEquals(50, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(100, 0, 0))
        assertEquals(90, IndependentStrategyAdaptiveLearner.calibratedMinimumScore(0, 100, 100))
    }
}
