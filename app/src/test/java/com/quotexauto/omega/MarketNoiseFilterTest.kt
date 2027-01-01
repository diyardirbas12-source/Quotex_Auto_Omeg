package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketNoiseFilterTest {
    @Test
    fun blocksAlternatingMicroCandles() {
        val bars = (0 until 30).map { i ->
            val close = if (i % 2 == 0) 50.001 else 49.999
            VisualCandle(i, 50.0, 50.01, 49.99, close, close >= 50.0)
        }
        val result = MarketNoiseFilter.evaluate(bars)
        assertTrue(result.blocked)
        assertTrue(result.noiseIndex >= MarketNoiseFilter.BLOCK_THRESHOLD)
    }

    @Test
    fun doesNotBlockCleanDirectionalMovement() {
        val bars = (0 until 30).map { i ->
            val open = 50.0 + i * 0.02
            val close = open + 0.015
            VisualCandle(i, open, close + 0.005, open - 0.005, close, true)
        }
        assertFalse(MarketNoiseFilter.evaluate(bars).blocked)
    }
}
