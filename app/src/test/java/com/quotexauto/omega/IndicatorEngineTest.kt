package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicatorEngineTest {
    @Test
    fun indicatorsRemainAvailableAsDiagnosticsWithoutCandleOhlc() {
        val closes = (0 until 60).map { 40.0 + it * 0.3 + kotlin.math.sin(it * 0.6) * 0.2 }
        val result = IndicatorEngine.evaluate(closes)

        assertEquals("WAIT", result.signal)
        assertNotNull(result.rsi)
        assertNotNull(result.macdLine)
        assertNotNull(result.macdSignal)
        assertNotNull(result.macdHistogram)
        assertTrue(result.reason.contains("غير مكتملة"))
    }

    @Test
    fun generalTrendNeedsFiftyClosedCandles() {
        val closes = (0 until 45).map { 40.0 + it * 0.5 }
        val result = IndicatorEngine.evaluate(closes)
        assertEquals("بيانات 50 شمعة مطلوبة", result.overallTrend)
        assertEquals("WAIT", result.signal)
    }

    @Test
    fun outputNeverUsesLegacyEntryRules() {
        val closes = (0 until 75).map { 100.0 + it * 0.4 }
        val result = IndicatorEngine.evaluate(closes)
        assertEquals("WAIT", result.signal)
    }
}
