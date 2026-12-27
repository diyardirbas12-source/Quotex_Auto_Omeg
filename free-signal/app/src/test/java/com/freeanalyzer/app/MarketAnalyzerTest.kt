package com.freeanalyzer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketAnalyzerTest {
    @Test
    fun rsiHandlesRisingFallingAndFlatSeries() {
        assertEquals(100.0, MarketAnalyzer.rsi((0..20).map { 100.0 + it }), 0.0001)
        assertEquals(0.0, MarketAnalyzer.rsi((0..20).map { 120.0 - it }), 0.0001)
        assertEquals(50.0, MarketAnalyzer.rsi((0..20).map { 100.0 }), 0.0001)
    }

    @Test
    fun emaProducesFiniteSmoothedValue() {
        val values = (0..60).map { 1.0 + it * 0.001 }
        assertTrue(MarketAnalyzer.ema(values, 9).isFinite())
    }

    @Test
    fun rejectsInsufficientCandles() {
        val bars = makeBars(59)
        assertThrows(IllegalArgumentException::class.java) {
            MarketAnalyzer.analyze(bars, bars.last().time + 60)
        }
    }

    @Test
    fun rejectsTimeGaps() {
        val bars = makeBars(80).toMutableList()
        bars[40] = bars[40].copy(time = bars[40].time + 60)
        assertThrows(IllegalArgumentException::class.java) {
            MarketAnalyzer.analyze(bars, bars.last().time + 60)
        }
    }

    @Test
    fun rejectsAnUnclosedLastCandle() {
        val bars = makeBars(80)
        assertThrows(IllegalArgumentException::class.java) {
            MarketAnalyzer.analyze(bars, bars.last().time + 59)
        }
    }

    @Test
    fun extremeRsiProducesWait() {
        val bars = makeBars(80, 0.001)
        val result = MarketAnalyzer.analyze(bars, bars.last().time + 60)
        assertEquals("WAIT", result.direction)
    }

    private fun makeBars(count: Int, step: Double = 0.00003): List<Candle> {
        val start = 1_700_000_000L
        var previous = 1.10
        return (0 until count).map { i ->
            val close = 1.10 + i * step
            val open = previous
            val high = maxOf(open, close) + 0.00002
            val low = minOf(open, close) - 0.00002
            previous = close
            Candle(start + i * 60L, open, high, low, close)
        }
    }
}
