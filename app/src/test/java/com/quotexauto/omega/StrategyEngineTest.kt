package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class StrategyEngineTest {
    @Test
    fun onlyEmaMandatoryThreeOfFourStrategyIsUsed() {
        assertEquals("EMA 9/21 · 3-of-4 · RSI M1", StrategyEngine.SIMPLE_MOMENTUM)
    }

    @Test
    fun requiresThirtyClosedCandles() {
        val closes = (0 until 29).map { 100.0 + it * 0.1 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("WAIT", result.signal)
        assertTrue(result.reason.contains("30"))
    }

    @Test
    fun clearBullishMomentumProducesUp() {
        val closes = bullishSeries()
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("UP", result.signal)
        assertEquals(StrategyEngine.SIMPLE_MOMENTUM, result.strategyName)
        assertTrue(result.strengthScore >= 81)
        assertTrue(result.reason.contains("توافق الشروط"))
    }

    @Test
    fun clearBearishMomentumProducesDown() {
        val closes = bullishSeries().map { 250.0 - it }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("DOWN", result.signal)
        assertEquals(StrategyEngine.SIMPLE_MOMENTUM, result.strategyName)
        assertTrue(result.strengthScore >= 81)
        assertTrue(result.reason.contains("توافق الشروط"))
    }

    @Test
    fun threeAlignedVotesCanSignalDespiteOppositeCandle() {
        val closes = bullishSeries()
        val bars = candles(closes).toMutableList()
        val lastIndex = bars.lastIndex
        val last = bars[lastIndex]
        bars[lastIndex] = last.copy(
            open = last.close + 0.25,
            high = last.close + 0.30,
            low = last.close - 0.12,
            bullish = false
        )

        val result = StrategyEngine.evaluate(closes, bars)

        assertEquals("UP", result.signal)
        assertTrue(result.strengthScore >= 81)
    }

    @Test
    fun bearishEmaDirectionRemainsMandatoryWithBullishLastCandle() {
        val closes = bullishSeries().map { 250.0 - it }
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
        assertTrue(result.strengthScore >= 81)
    }

    @Test
    fun emaDirectionIsMandatoryEvenWhenOtherThreeUpVotesAgree() {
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
    fun validThirtyCandleSeriesDoesNotStayInWait() {
        val closes = (0 until 30).map { index ->
            100.0 + index * 0.18 + sin(index * 0.4) * 0.12
        }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertTrue(result.signal == "UP" || result.signal == "DOWN")
    }

    @Test
    fun twoOfFourConditionsDoNotCreateAnEntrySignal() {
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
        assertTrue(result.strengthScore < 70)
    }

    @Test
    fun flatMarketDoesNotCreateAnEntryWithoutThreeOfFourVotes() {
        val closes = (0 until 60).map { index ->
            100.0 + sin(index * 0.9) * 0.08
        }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertTrue(result.signal == "WAIT" || result.signal == "UP" || result.signal == "DOWN")
        if (result.signal == "UP" || result.signal == "DOWN") {
            assertTrue(result.strengthScore >= 70)
            assertTrue(result.reason.contains("3/4"))
        }
    }

    @Test
    fun mixedMomentumDoesNotForceWaitWhenDataIsValid() {
        val closes = (0 until 60).map { index ->
            100.0 + index * 0.015 + sin(index * 0.8) * 0.55
        }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertTrue(result.signal == "UP" || result.signal == "DOWN")
    }

    @Test
    fun outputIsRestrictedToUpDownOrWait() {
        val closes = (0..120).map { index ->
            100.0 + index * 0.12 + sin(index * 0.7) * 0.8
        }
        val result = StrategyEngine.evaluate(closes, candles(closes))
        assertTrue(result.signal in setOf("UP", "DOWN", "WAIT"))
    }

    private fun bullishSeries(): List<Double> =
        (0 until 60).map { index ->
            100.0 + index * 0.15 + sin(index * 1.1) * 0.7
        }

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
