package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartIndicatorTest {
    @Test
    fun recognizesTypicalQuotexCandleColors() {
        assertEquals(1, ChartVisionAnalyzer.candleColorKind(0xFF12B879.toInt()))
        assertEquals(-1, ChartVisionAnalyzer.candleColorKind(0xFFE6534B.toInt()))
    }

    @Test
    fun rejectsNeutralAndBlueInterfaceColors() {
        assertEquals(0, ChartVisionAnalyzer.candleColorKind(0xFF858A96.toInt()))
        assertEquals(0, ChartVisionAnalyzer.candleColorKind(0xFF2688E8.toInt()))
    }

    @Test
    fun waitsUntilAtLeastFiftyClosedCandlesAreAvailable() {
        val result = IndicatorEngine.evaluate((0 until 49).map { -500.0 + it })
        assertEquals("WAIT", result.signal)
        assertEquals(49, result.closedCandles)
        assertTrue(result.reason.contains("50"))
    }

    @Test
    fun calculatesIndicatorsWhenFiftyClosedCandlesAreAvailable() {
        val closes = (0 until 50).map { index ->
            -500.0 + index * 0.7 + kotlin.math.sin(index.toDouble() * 0.8) * 5.0
        }
        val result = IndicatorEngine.evaluate(closes)
        assertEquals(48, result.closedCandles)
        assertNotNull(result.rsi)
        assertTrue(result.rsi!! in 0.0..100.0)
    }
}
