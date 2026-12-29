package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicatorEngineTest {
    @Test
    fun lightweightDiagnosticsDoNotCalculateLegacyOscillatorsOrEmitSignals() {
        val closes = (0 until 60).map { 40.0 + it * 0.3 + kotlin.math.sin(it * 0.6) * 0.2 }
        val result = IndicatorEngine.evaluate(closes)

        assertEquals("SCAN", result.signal)
        assertNull(result.rsi)
        assertNull(result.macdLine)
        assertNull(result.macdSignal)
        assertNull(result.macdHistogram)
        assertEquals("غير مستخدم", result.macdTrend)
        assertEquals(BollingerMaEngine.STRATEGY_NAME, result.strategyName)
        assertTrue(result.reason.contains("Bollinger Bands + EMA20/EMA40"))
    }

    @Test
    fun risingPriceDiagnosticsIdentifyEma20AboveEma40WithoutCreatingAnEntry() {
        val closes = (0 until 45).map { 40.0 + it * 0.5 }
        val result = IndicatorEngine.evaluate(closes)

        assertEquals("SCAN", result.signal)
        assertEquals("EMA20 أعلى EMA40 والسعر أعلى المتوسط", result.emaTrend)
        assertEquals("تحليل BB/MA على M1", result.overallTrend)
        assertEquals(BollingerMaEngine.STRATEGY_NAME, result.strategyName)
    }

    @Test
    fun strongTrendInDiagnosticsNeverBypassesTheBbmaEntryEngine() {
        val closes = (0 until 75).map { 100.0 + it * 0.4 }
        val result = IndicatorEngine.evaluate(closes)

        assertEquals("SCAN", result.signal)
        assertEquals(BollingerMaEngine.STRATEGY_NAME, result.strategyName)
        assertNull(result.modelPrediction)
    }
}
