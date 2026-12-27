package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FourMinuteTrendEntryEngineTest {
    @Test
    fun combinesOnlyFourConsecutiveM1Candles() {
        val history = (0 until 12).map { index ->
            val open = 100.0 + index * 0.1
            ScreenM1Candle(index * 60_000L, open, open + 0.2, open - 0.1, open + 0.1)
        }
        assertEquals(3, FourMinuteTrendEntryEngine.aggregateFourMinute(history).size)
        assertEquals(2, FourMinuteTrendEntryEngine.aggregateFourMinute(
            history.filterNot { it.timestampMillis == 2L * 60_000L }
        ).size)
    }

    @Test
    fun producesUpSignalFromSimpleM4TrendAndM1Confirmation() {
        val history = (0 until 40).map { index ->
            val close = 100.0 + index * 0.18
            val open = close - 0.08
            ScreenM1Candle(index * 60_000L, open, close + 0.12, open - 0.10, close)
        }
        val last = history.last()
        val forming = VisualCandle(
            x = 50, open = last.close, high = last.close + 0.20,
            low = last.close - 0.05, close = last.close + 0.16, bullish = true
        )
        val result = FourMinuteTrendEntryEngine.evaluate(
            history, forming, IndicatorEngine.waitDecision("test", history.size)
        )
        assertEquals("UP", result.signal)
        assertEquals("M4 Trend + M1 Confirmation", result.strategyName)
        assertTrue(result.closedCandles >= FourMinuteTrendEntryEngine.MIN_M4_CANDLES)
        assertTrue(result.strengthScore >= FourMinuteTrendEntryEngine.MIN_ENTRY_SCORE)
    }

    @Test
    fun producesDownSignalFromSimpleM4TrendAndM1Confirmation() {
        val history = (0 until 40).map { index ->
            val close = 110.0 - index * 0.18
            val open = close + 0.08
            ScreenM1Candle(index * 60_000L, open, open + 0.10, close - 0.12, close)
        }
        val last = history.last()
        val forming = VisualCandle(
            x = 50, open = last.close, high = last.close + 0.05,
            low = last.close - 0.20, close = last.close - 0.16, bullish = false
        )
        val result = FourMinuteTrendEntryEngine.evaluate(
            history, forming, IndicatorEngine.waitDecision("test", history.size)
        )
        assertEquals("DOWN", result.signal)
    }

    @Test
    fun reportsRealCompletedM4CountForShortVisibleHistory() {
        val history = (0 until 20).map { index ->
            val close = 100.0 + index * 0.1
            ScreenM1Candle(index * 60_000L, close - 0.05, close + 0.1, close - 0.1, close)
        }
        val result = FourMinuteTrendEntryEngine.evaluate(
            history, null, IndicatorEngine.waitDecision("test", history.size)
        )
        assertEquals("SCAN", result.signal)
        assertEquals(5, result.closedCandles)
    }
}
