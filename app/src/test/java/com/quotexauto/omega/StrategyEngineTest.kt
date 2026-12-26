package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class StrategyEngineTest {
    @Test
    fun onlyOneStrictEmaAdxThreeOfFourStrategyIsActive() {
        assertEquals("Adaptive EMA 9/21 · 3-of-4 · ADX/DI · Structure M1", StrategyEngine.SIMPLE_MOMENTUM)
    }

    @Test
    fun requiresThirtyClosedCandlesNotFifty() {
        val closes = (0 until 29).map { 100.0 + it * 0.1 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("WAIT", result.signal)
        assertTrue(result.reason.contains("30"))
    }

    @Test
    fun clearBullishTrendCanSignalWithThirtyClosedCandles() {
        val closes = bullishSeries(30)
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("UP", result.signal)
        assertTrue(result.strengthScore >= 80)
        assertTrue(result.reason.contains("ADX="))
        assertTrue(result.reason.contains("التأكيدات"))
    }

    @Test
    fun clearBearishTrendCanSignalWithThirtyClosedCandles() {
        val closes = bullishSeries(30).map { 250.0 - it }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("DOWN", result.signal)
        assertTrue(result.strengthScore >= 80)
    }

    @Test
    fun longerBullishTrendStillPassesStrictCoreFilters() {
        val closes = bullishSeries(60)
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("UP", result.signal)
        assertTrue(result.strengthScore >= 80)
    }

    @Test
    fun longerBearishTrendStillPassesStrictCoreFilters() {
        val closes = bullishSeries(60).map { 250.0 - it }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("DOWN", result.signal)
        assertTrue(result.strengthScore >= 80)
    }

    @Test
    fun threeAlignedVotesCanStillPassWithOneOppositeCandleVote() {
        val closes = bullishSeries(60)
        val bars = candles(closes).toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = last.copy(
            open = last.close + 0.25,
            high = last.close + 0.30,
            low = last.close - 0.12,
            bullish = false
        )

        val result = StrategyEngine.evaluate(closes, bars)

        assertEquals("UP", result.signal)
    }

    @Test
    fun bearishEmaDirectionRemainsMandatoryWithBullishLastCandle() {
        val closes = bullishSeries(60).map { 250.0 - it }
        val bars = candles(closes).toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = last.copy(
            open = last.close - 0.25,
            high = last.close + 0.10,
            low = last.close - 0.35,
            bullish = true
        )

        val result = StrategyEngine.evaluate(closes, bars)

        assertEquals("DOWN", result.signal)
    }

    @Test
    fun emaDirectionCannotBeBypassedByOtherBullishVotes() {
        val closes = (0 until 59).map { index -> 110.0 - index * 0.1 } + 105.7
        val bars = candles(closes).toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = last.copy(
            open = last.close - 0.8,
            high = last.close + 0.1,
            low = last.close - 0.9,
            bullish = true
        )

        val result = StrategyEngine.evaluate(closes, bars)

        assertTrue(result.signal != "UP")
    }

    @Test
    fun twoOfFourVotesNeverCreateAnEntry() {
        val closes = (0 until 59).map { index -> 100.0 + index * 0.1 } + 105.0
        val bars = candles(closes).toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = last.copy(
            open = last.close + 0.8,
            high = last.close + 0.9,
            low = last.close - 0.1,
            bullish = false
        )

        val result = StrategyEngine.evaluate(closes, bars)

        assertEquals("WAIT", result.signal)
    }

    @Test
    fun sidewaysMarketFailsMandatoryTrendStrengthFilters() {
        val closes = (0 until 60).map { 100.0 + sin(it * 0.9) * 0.08 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("WAIT", result.signal)
        assertTrue(result.reason.contains("ADX") || result.reason.contains("3/4"))
    }

    @Test
    fun noisyMixedMarketDoesNotForceAnEntry() {
        val closes = (0 until 60).map { 100.0 + it * 0.015 + sin(it * 0.8) * 0.55 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("WAIT", result.signal)
    }

    @Test
    fun overextendedTrendIsRejectedInsteadOfChasing() {
        val closes = (0 until 60).map { 100.0 + it * 0.18 + sin(it * 0.4) * 0.12 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("WAIT", result.signal)
        assertTrue(result.reason.contains("التأكيدات") || result.reason.contains("RSI") || result.reason.contains("ممتد"))
    }

    @Test
    fun mismatchedScreenCloseInvalidatesTheWholeDecision() {
        val closes = bullishSeries(60)
        val bars = candles(closes).toMutableList()
        bars[bars.lastIndex] = bars.last().copy(close = bars.last().close + 1.0)

        val result = StrategyEngine.evaluate(closes, bars)

        assertEquals("WAIT", result.signal)
        assertTrue(result.reason.contains("غير متسقة"))
    }

    @Test
    fun nonIncreasingCandlePositionsInvalidateTheWholeDecision() {
        val closes = bullishSeries(60)
        val bars = candles(closes).toMutableList()
        bars[30] = bars[30].copy(x = bars[29].x)

        val result = StrategyEngine.evaluate(closes, bars)

        assertEquals("WAIT", result.signal)
        assertTrue(result.reason.contains("غير متسقة"))
    }

    @Test
    fun outputIsRestrictedToUpDownOrWait() {
        val closes = (0..120).map { 100.0 + it * 0.12 + sin(it * 0.7) * 0.8 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertTrue(result.signal in setOf("UP", "DOWN", "WAIT"))
    }

    private fun bullishSeries(size: Int): List<Double> =
        (0 until size).map { 100.0 + it * 0.15 + sin(it * 1.1) * 0.7 }

    private fun candles(closes: List<Double>): List<VisualCandle> =
        closes.mapIndexed { index, close ->
            val open = if (index == 0) close - 0.1 else closes[index - 1]
            VisualCandle(
                x = index,
                open = open,
                high = max(open, close) + 0.10,
                low = min(open, close) - 0.12,
                close = close,
                bullish = close > open
            )
        }
}
