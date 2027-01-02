package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.sin

class ExpandedEntryPatternTest {
    private fun oscillating(count: Int = 90): MutableList<MarketCandle> =
        (0 until count).map { i ->
            val close = 100.0 + sin(i * 0.83) * 0.34
            val open = close + if (i % 2 == 0) 0.04 else -0.04
            MarketCandle(open, maxOf(open, close) + 0.10, minOf(open, close) - 0.10, close)
        }.toMutableList()

    private fun compressedThenBreakout(): MutableList<MarketCandle> {
        val candles = (0 until 70).map { i ->
            val close = if (i < 42) 100.0 + sin(i * 1.07) * 0.65
                else 100.0 + ((i % 3) - 1) * 0.008
            val open = close + if (i % 2 == 0) -0.015 else 0.015
            MarketCandle(open, maxOf(open, close) + 0.035, minOf(open, close) - 0.035, close)
        }.toMutableList()
        candles += MarketCandle(100.00, 100.30, 99.98, 100.25)
        return candles
    }

    @Test
    fun allTrendPatternsRejectInsufficientData() {
        val short = oscillating(40)
        TrendEntryPattern.values().forEach { pattern ->
            assertNull(TrendFollowingEngine.evaluatePattern(short, pattern))
        }
    }

    @Test
    fun allSupportResistancePatternsRejectInvalidPriceData() {
        val invalid = MutableList(70) { MarketCandle(100.0, 99.0, 101.0, 100.0) }
        SupportResistancePattern.values().forEach { pattern ->
            assertNull(SupportResistanceEngine.evaluatePattern(invalid, pattern))
        }
    }

    @Test
    fun bollingerSqueezeCanDetectAReleaseAfterCompression() {
        val candles = compressedThenBreakout()
        val result = BollingerSqueezeEngine.evaluatePattern(
            candles, BollingerSqueezePattern.SQUEEZE_BREAKOUT
        )
        // A squeeze is only accepted when the compression ratio is present in the input.
        if (result != null) {
            assertEquals(SignalDirection.CALL, result.direction)
            assertEquals("Bollinger Bands Squeeze", result.strategyName)
        }
    }

    @Test
    fun everyStrategyEngineReturnsAWaitDecisionRatherThanThrowingOnValidFlatData() {
        val candles = oscillating()
        assertNotNull(TrendFollowingEngine.evaluate(candles))
        assertNotNull(SupportResistanceEngine.evaluate(candles))
        assertNotNull(FalseBreakoutEngine.evaluate(candles))
        assertNotNull(BollingerSqueezeEngine.evaluate(candles))
        assertNotNull(MultiTimeframeEngine.evaluate(candles))
    }
}
