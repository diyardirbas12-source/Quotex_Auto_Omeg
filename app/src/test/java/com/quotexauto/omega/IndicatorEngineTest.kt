package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicatorEngineTest {
    @Test
    fun bullishConfluenceProducesUp() {
        val closes = mutableListOf(100.0)
        val pattern = listOf(1.0, 1.0, -1.0, 1.0, -1.0)
        repeat(140) { index ->
            closes.add(closes.last() + pattern[index % pattern.size])
        }
        repeat(5) { index ->
            closes.add(closes.last() + if (index % 4 == 3) -0.5 else 1.0)
        }

        val result = IndicatorEngine.evaluate(closes)
        assertEquals("UP", result.signal)
        assertEquals("UP", result.emaTrend)
        assertEquals("UP", result.macdTrend)
        assertNotNull(result.rsi)
        assertTrue(result.rsi!! in 52.0..68.0)
    }

    @Test
    fun bearishConfluenceProducesDown() {
        val closes = mutableListOf(100.0)
        val pattern = listOf(-1.0, -1.0, 1.0, -1.0, 1.0)
        repeat(140) { index ->
            closes.add(closes.last() + pattern[index % pattern.size])
        }
        repeat(5) { index ->
            closes.add(closes.last() + if (index % 4 == 3) 0.5 else -1.0)
        }

        val result = IndicatorEngine.evaluate(closes)
        assertEquals("DOWN", result.signal)
        assertEquals("DOWN", result.emaTrend)
        assertEquals("DOWN", result.macdTrend)
        assertNotNull(result.rsi)
        assertTrue(result.rsi!! in 32.0..48.0)
    }

    @Test
    fun insufficientCandlesAlwaysWait() {
        val result = IndicatorEngine.evaluate((0 until 20).map { it.toDouble() })
        assertEquals("WAIT", result.signal)
        assertEquals(20, result.closedCandles)
    }
}
