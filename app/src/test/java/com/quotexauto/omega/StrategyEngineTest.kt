package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class StrategyEngineTest {
    @Test
    fun onlyEmaTrendPullbackStrategyIsNamed() {
        assertEquals("EMA Trend-Pullback M1", StrategyEngine.TREND_PULLBACK)
    }

    @Test
    fun insufficientClosedCandlesNeverProduceEntry() {
        val closes = (0 until 49).map { 100.0 + it * 0.2 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("WAIT", result.signal)
        assertTrue(result.reason.contains("50"))
    }

    @Test
    fun bullishTrendPullbackWithAllConfirmationsProducesUp() {
        val closes = bullishPattern()
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("UP", result.signal)
        assertEquals(StrategyEngine.TREND_PULLBACK, result.strategyName)
        assertTrue(result.strengthScore >= 70)
        assertTrue(result.reason.contains("ADX"))
    }

    @Test
    fun bearishTrendPullbackWithAllConfirmationsProducesDown() {
        val bullish = bullishPattern()
        val closes = bullish.map { 200.0 - it }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("DOWN", result.signal)
        assertEquals(StrategyEngine.TREND_PULLBACK, result.strategyName)
        assertTrue(result.strengthScore >= 70)
        assertTrue(result.reason.contains("ADX"))
    }

    @Test
    fun extendedOverboughtMoveIsNotChased() {
        val closes = (0..74).map { 100.0 + it * 0.4 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("WAIT", result.signal)
    }

    @Test
    fun outputIsRestrictedToUpDownOrWait() {
        val closes = (0..120).map { index ->
            100.0 + index * 0.12 + sin(index * 0.7) * 0.8
        }
        val result = StrategyEngine.evaluate(closes, candles(closes))
        assertTrue(result.signal in setOf("UP", "DOWN", "WAIT"))
    }

    private fun bullishPattern(): List<Double> {
        val closes = MutableList(75) { index ->
            100.0 + index * 0.05 + sin(index * 1.1) * 0.45
        }
        for (index in 71..73) {
            closes[index] = closes[index - 1] - 0.12
        }
        closes[74] = closes[73] + 0.38
        return closes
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
