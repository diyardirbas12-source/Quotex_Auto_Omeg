package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineStrategyTrainerTest {
    @Test
    fun onlineWeightsStayNormalizedAndBounded() {
        var weights = StrategyWeights.DEFAULT
        repeat(500) {
            weights = StrategyWeightMath.update(
                weights, trend = 0.8, momentum = 0.6,
                priceAction = 0.4, secondary = 0.2,
                actualDirection = 1
            )
        }

        assertTrue(StrategyWeightMath.areValid(weights))
        assertEquals(1.0, weights.trend + weights.momentum + weights.priceAction + weights.secondary, 0.000001)
    }

    @Test
    fun trainingMovesWeightsTowardFeaturesThatPredictTheOutcome() {
        val baseline = StrategyWeights.DEFAULT
        val trained = StrategyWeightMath.update(
            baseline, trend = 0.9, momentum = -0.5,
            priceAction = -0.2, secondary = 0.1,
            actualDirection = 1
        )
        assertTrue(trained.trend > baseline.trend)
        assertTrue(trained.momentum < baseline.momentum)
    }
}
