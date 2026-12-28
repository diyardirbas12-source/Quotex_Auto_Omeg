package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class M1SequenceStructureAnalyzerTest {
    @Test
    fun recognizesBullishCandleSequenceWithBreakoutTrigger() {
        val history = flatHistory(46) + listOf(
            candle(46, 100.00, 100.15, 99.97, 100.12),
            candle(47, 100.12, 100.33, 100.08, 100.30),
            candle(48, 100.30, 100.51, 100.27, 100.48),
            candle(49, 100.48, 100.52, 100.38, 100.45)
        )
        val trigger = candle(50, 100.46, 100.75, 100.44, 100.70)
        val vote = M1SequenceStructureAnalyzer.candleSequence(history, trigger, "UP")
        assertNotNull(vote)
        assertEquals("UP", vote!!.direction)
        assertTrue(vote.score >= 82)
    }

    @Test
    fun recognizesBearishCandleSequenceWithBreakdownTrigger() {
        val history = flatHistory(46) + listOf(
            candle(46, 100.50, 100.53, 100.32, 100.35),
            candle(47, 100.35, 100.37, 100.15, 100.18),
            candle(48, 100.18, 100.21, 99.98, 100.02),
            candle(49, 100.02, 100.12, 99.98, 100.05)
        )
        val trigger = candle(50, 100.04, 100.06, 99.72, 99.76)
        val vote = M1SequenceStructureAnalyzer.candleSequence(history, trigger, "DOWN")
        assertNotNull(vote)
        assertEquals("DOWN", vote!!.direction)
        assertTrue(vote.score >= 82)
    }

    @Test
    fun failedUpsideBreakIsBearishAndUsesClosedCandles() {
        val history = flatHistory(49) + candle(49, 100.05, 100.68, 99.92, 100.10)
        val result = M1SequenceStructureAnalyzer.falseBreakoutFilter(history)
        assertNotNull(result)
        assertEquals("DOWN", result!!.direction)
        assertTrue(result.score >= 78)
        assertTrue(result.label.contains("صاعد كاذب"))
    }

    @Test
    fun failedDownsideBreakIsBullish() {
        val history = flatHistory(49) + candle(49, 99.95, 100.08, 99.32, 99.90)
        val result = M1SequenceStructureAnalyzer.falseBreakoutFilter(history)
        assertNotNull(result)
        assertEquals("UP", result!!.direction)
        assertTrue(result.score >= 78)
        assertTrue(result.label.contains("هابط كاذب"))
    }

    @Test
    fun acceptedBreakoutClosingOutsideRangeIsNotFlaggedAsFalse() {
        val history = flatHistory(49) + candle(49, 100.05, 100.68, 99.92, 100.55)
        assertNull(M1SequenceStructureAnalyzer.falseBreakoutFilter(history))
    }

    @Test
    fun flatHistoryDoesNotCreateAChangeOfCharacterSignal() {
        assertNull(M1SequenceStructureAnalyzer.changeOfCharacter(flatHistory(50)))
    }

    @Test
    fun weakOrUnfinishedHistoryCannotCreateSequenceOrFalseBreakVote() {
        val short = flatHistory(10)
        val trigger = candle(10, 100.0, 100.3, 99.9, 100.2)
        assertNull(M1SequenceStructureAnalyzer.candleSequence(short, trigger, "UP"))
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
