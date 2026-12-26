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
        repeat(140) { index -> closes.add(closes.last() + pattern[index % pattern.size]) }
        repeat(5) { index -> closes.add(closes.last() + if (index % 4 == 3) -0.5 else 1.0) }

        val result = IndicatorEngine.evaluate(closes)
        assertEquals("UP", result.signal)
        assertEquals("UP", result.emaTrend)
        assertEquals("UP", result.macdTrend)
        assertEquals("صاعد", result.directionBias)
        assertNotNull(result.rsi)
        assertNotNull(result.macdLine)
        assertNotNull(result.macdSignal)
        assertNotNull(result.macdHistogram)
        assertTrue(result.rsi!! in 52.0..68.0)
        assertTrue(result.strengthScore in 42..100)
    }

    @Test
    fun bearishConfluenceProducesDown() {
        val closes = mutableListOf(100.0)
        val pattern = listOf(-1.0, -1.0, 1.0, -1.0, 1.0)
        repeat(140) { index -> closes.add(closes.last() + pattern[index % pattern.size]) }
        repeat(5) { index -> closes.add(closes.last() + if (index % 4 == 3) 0.5 else -1.0) }

        val result = IndicatorEngine.evaluate(closes)
        assertEquals("DOWN", result.signal)
        assertEquals("DOWN", result.emaTrend)
        assertEquals("DOWN", result.macdTrend)
        assertEquals("هابط", result.directionBias)
        assertNotNull(result.rsi)
        assertNotNull(result.macdHistogram)
        assertTrue(result.rsi!! in 32.0..48.0)
        assertTrue(result.strengthScore in 42..100)
    }

    @Test
    fun insufficientDataStillReportsAnInitialDirectionalScore() {
        val closes = (0 until 20).map { 40.0 + it * 0.5 }
        val result = IndicatorEngine.evaluate(closes)
        assertEquals("WAIT", result.signal)
        assertTrue(result.strengthScore > 0)
        assertEquals("صاعد", result.instantTrend)
    }

    @Test
    fun generalTrendNeedsFiftyClosedCandles() {
        val closes = (0 until 45).map { 40.0 + it * 0.5 }
        val result = IndicatorEngine.evaluate(closes)
        assertEquals("بيانات 50 شمعة مطلوبة", result.overallTrend)
        assertEquals("WAIT", result.signal)
    }
}
