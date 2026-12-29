package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class M1SequenceStructureAnalyzerTest {
    @Test
    fun failedUpsideBreakIsBearishAndUsesClosedCandles() {
        val history = flatHistory(49) + candle(49, 100.05, 100.68, 99.92, 100.10)
        val result = M1SequenceStructureAnalyzer.falseBreakoutFilter(history)
        assertEquals("DOWN", result?.direction)
        assertTrue(result!!.score >= 74)
        assertTrue(result.label.contains("صاعد كاذب"))
    }

    @Test
    fun failedDownsideBreakIsBullish() {
        val history = flatHistory(49) + candle(49, 99.95, 100.08, 99.32, 99.90)
        val result = M1SequenceStructureAnalyzer.falseBreakoutFilter(history)
        assertEquals("UP", result?.direction)
        assertTrue(result!!.score >= 74)
        assertTrue(result.label.contains("هابط كاذب"))
    }

    @Test
    fun breakoutThatClosesOutsideTheRangeIsNotAFalseBreak() {
        val history = flatHistory(49) + candle(49, 100.05, 100.68, 99.92, 100.55)
        assertNull(M1SequenceStructureAnalyzer.falseBreakoutFilter(history))
    }

    @Test
    fun flatMarketDoesNotCreateATrendPullbackSetup() {
        val history = flatHistory(50)
        val trigger = candle(50, 100.02, 100.18, 99.98, 100.14)
        assertNull(M1SequenceStructureAnalyzer.trendContinuation(history, trigger, "UP"))
        assertNull(M1SequenceStructureAnalyzer.trendContinuation(history, trigger, "DOWN"))
    }

    @Test
    fun shortHistoryCannotCreateEitherSetup() {
        val short = flatHistory(20)
        val trigger = candle(20, 100.0, 100.3, 99.9, 100.2)
        assertNull(M1SequenceStructureAnalyzer.trendContinuation(short, trigger, "UP"))
        assertNull(M1SequenceStructureAnalyzer.falseBreakoutFilter(short))
    }

    private fun flatHistory(size: Int): List<VisualCandle> =
        (0 until size).map { index ->
            candle(index, 100.0, 100.20, 99.80, 100.02)
        }

    private fun candle(index: Int, open: Double, high: Double, low: Double, close: Double) =
        VisualCandle(
            x = index,
            open = open,
            high = max(high, max(open, close)),
            low = min(low, min(open, close)),
            close = close,
            bullish = close >= open
        )
}
