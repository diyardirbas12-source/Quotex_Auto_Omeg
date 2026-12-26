package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicatorEngineTest {
    @Test
    fun monotonicRunReportsIndicatorsButDoesNotChaseExtendedMove() {
        val closes = (0..100).map { 100.0 + it * 0.4 }
        val result = IndicatorEngine.evaluate(closes)

        assertEquals("WAIT", result.signal)
        assertNotNull(result.rsi)
        assertNotNull(result.macdLine)
        assertNotNull(result.macdSignal)
        assertNotNull(result.macdHistogram)
        assertEquals(100.0, result.rsi!!, 0.001)
        assertTrue(result.strengthScore in 0..100)
    }

    @Test
    fun generalTrendNeedsFiftyClosedCandles() {
        val closes = (0 until 45).map { 40.0 + it * 0.5 }
        val result = IndicatorEngine.evaluate(closes)
        assertEquals("بيانات 50 شمعة مطلوبة", result.overallTrend)
        assertEquals("WAIT", result.signal)
    }
}
