package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SignalExpiryOptimizerTest {
    @Test
    fun doesNotRecommendLongerExpiryWithoutEnoughHistory() {
        val bars = (0 until 20).map { i ->
            val open = 50.0 + i * 0.01
            val close = open + 0.005
            VisualCandle(i, open, close + 0.01, open - 0.01, close, true)
        }
        val result = SignalExpiryOptimizer.optimize("T01", bars)
        assertEquals(1, result.minutes)
        assertFalse(result.supported)
    }
}
