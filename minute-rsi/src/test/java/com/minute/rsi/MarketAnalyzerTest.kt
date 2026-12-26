package com.minute.rsi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MarketAnalyzerTest {
    @Test
    fun rsiHandlesRisingFallingAndFlatSeries() {
        val rising = (0..20).map { 100.0 + it }
        val falling = (0..20).map { 120.0 - it }
        val flat = (0..20).map { 100.0 }
        assertEquals(100.0, MarketAnalyzer.rsi(rising), 0.0001)
        assertEquals(0.0, MarketAnalyzer.rsi(falling), 0.0001)
        assertEquals(50.0, MarketAnalyzer.rsi(flat), 0.0001)
    }

    @Test
    fun emaReturnsFiniteValue() {
        val values = (0..40).map { 1.0 + it * 0.001 }
        val value = MarketAnalyzer.ema(values, 9)
        assertEquals(true, value.isFinite())
        assertEquals(true, value > values.first())
    }

    @Test
    fun rejectsMissingMinute() {
        val bars = makeBars().toMutableList()
        bars[40] = bars[40].copy(time = bars[40].time + 60L)
        assertThrows(IllegalArgumentException::class.java) {
            MarketAnalyzer.analyze(bars, bars.last().time + 61L)
        }
    }

    @Test
    fun rejectsUnclosedLastBar() {
        val bars = makeBars()
        assertThrows(IllegalArgumentException::class.java) {
            MarketAnalyzer.analyze(bars, bars.last().time + 59L)
        }
    }

    @Test
    fun rejectsInvalidOhlc() {
        val bars = makeBars().toMutableList()
        bars[20] = bars[20].copy(high = bars[20].low - 0.01)
        assertThrows(IllegalArgumentException::class.java) {
            MarketAnalyzer.analyze(bars, bars.last().time + 61L)
        }
    }

    @Test
    fun returnsWaitWhenMarketIsClosed() {
        val bars = makeBars()
        val result = MarketAnalyzer.analyze(bars, bars.last().time + 61L, false)
        assertEquals("WAIT", result.direction)
    }

    private fun makeBars(): List<Candle> {
        val start = 1_800_000_000L
        var previous = 1.10000
        return (0 until 80).map { i ->
            val close = 1.10000 + i * 0.00005
            val open = previous
            val high = maxOf(open, close) + 0.00003
            val low = minOf(open, close) - 0.00003
            previous = close
            Candle(start + i * 60L, open, high, low, close)
        }
    }
}
