package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HourlyTrendEntryEngineTest {
    @Test
    fun detectsUpTrendFromCompletedHourlyCandles() {
        val candles = (0 until 12).map { i ->
            val open = 30.0 + i * 0.7
            VisualCandle(i, open, open + 0.8, open - 0.1, open + 0.6, true)
        }
        val result = HourlyTrendEntryEngine.evaluate(
            candles, IndicatorEngine.waitDecision("test", candles.size)
        )
        assertEquals("UP", result.signal)
        assertEquals("H1 Trend (EMA 3/6)", result.strategyName)
        assertTrue(result.closedCandles >= HourlyTrendEntryEngine.MIN_H1_CANDLES)
        assertTrue(result.strengthScore >= HourlyTrendEntryEngine.MIN_ENTRY_SCORE)
    }

    @Test
    fun detectsDownTrendFromCompletedHourlyCandles() {
        val candles = (0 until 12).map { i ->
            val open = 80.0 - i * 0.7
            VisualCandle(i, open, open + 0.1, open - 0.8, open - 0.6, false)
        }
        val result = HourlyTrendEntryEngine.evaluate(
            candles, IndicatorEngine.waitDecision("test", candles.size)
        )
        assertEquals("DOWN", result.signal)
    }

    @Test
    fun doesNotIssueDirectionWithTooFewHourlyCandles() {
        val candles = (0 until 5).map { i ->
            val open = 40.0 + i
            VisualCandle(i, open, open + 2.0, open - 1.0, open + 1.0, true)
        }
        val result = HourlyTrendEntryEngine.evaluate(
            candles, IndicatorEngine.waitDecision("test", candles.size)
        )
        assertEquals("SCAN", result.signal)
        assertEquals(5, result.closedCandles)
    }
}
