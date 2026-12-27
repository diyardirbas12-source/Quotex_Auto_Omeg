package com.quotexauto.omega

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin

class MarketStructureAdvancedTest {
    private fun trendBars(up: Boolean): List<VisualCandle> {
        var price = 100.0
        return (0 until 110).map { i ->
            val drift = if (up) 0.16 else -0.16
            val open = price
            val close = open + drift + sin(i * 0.22) * 0.06
            val high = maxOf(open, close) + 0.08
            val low = minOf(open, close) - 0.08
            price = close
            VisualCandle(i, open, high, low, close, close >= open)
        }
    }

    @Test
    fun marketStructureAlwaysReturnsFiniteScoresForValidData() {
        listOf(true, false).forEach { up ->
            val result = MarketStructure.evaluate(trendBars(up))
            assertTrue(result.score.isFinite())
            assertTrue(result.score in -1.0..1.0)
            assertNotEquals("غير محدد", result.regime)
        }
    }

    @Test
    fun invalidCandleSeriesIsRejected() {
        val result = MarketStructure.evaluate(List(40) {
            VisualCandle(it, 10.0, 9.0, 8.0, 8.5, false)
        })
        assertEquals("غير محدد", result.regime)
        assertNull(result.event)
    }
}
