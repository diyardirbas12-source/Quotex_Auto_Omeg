package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class IndependentStrategyPack100Test {
    @Test
    fun catalogueHasOneHundredDistinctIndependentStrategies() {
        val engines = IndependentStrategyCatalogue.all()
        assertEquals(100, engines.size)
        assertEquals(100, engines.map { it.id }.distinct().size)
        assertEquals(100, engines.map { it.name }.distinct().size)
        IndependentStrategyFamily.values().forEach { family ->
            assertEquals(20, engines.count { it.family == family })
        }
        assertEquals(100, IndependentStrategyCatalogue.names().distinct().size)
    }

    @Test
    fun everyEngineCanEvaluateClosedHistoryWithoutThrowingOrBorrowingAnotherName() {
        val base = IndicatorDecision(
            signal = "SCAN",
            rsi = null,
            emaTrend = "غير محسوم",
            macdTrend = "غير مستخدم",
            reason = "اختبار",
            closedCandles = 80
        )
        val scenarios = listOf(
            makeBars(rising = true),
            makeBars(rising = false),
            makeBars(rising = true, choppy = true)
        )
        IndependentStrategyCatalogue.all().forEach { engine ->
            scenarios.forEach { closed ->
                val last = closed.last()
                val forming = VisualCandle(
                    x = last.x + 20,
                    open = last.close,
                    high = last.close + 0.11,
                    low = last.close - 0.03,
                    close = last.close + 0.08,
                    bullish = true
                )
                val result = engine.evaluate(closed, forming, base)
                assertEquals(engine.name, result.strategyName)
                assertTrue(result.signal == "SCAN" || result.signal == "UP" || result.signal == "DOWN")
                assertTrue(result.strengthScore in 0..100)
                assertTrue(result.reason.isNotBlank())
            }
        }
    }

    private fun makeBars(rising: Boolean, choppy: Boolean = false): List<VisualCandle> =
        (0 until 80).map { i ->
            val direction = if (rising) 1.0 else -1.0
            val wave = sin(i * 0.61) * if (choppy) 0.18 else 0.045
            val close = 100.0 + direction * i * 0.065 + wave
            val open = close - direction * (0.025 + absWave(i) * 0.015)
            val high = maxOf(open, close) + 0.065
            val low = minOf(open, close) - 0.065
            VisualCandle(
                x = i * 20,
                open = open,
                high = high,
                low = low,
                close = close,
                bullish = close >= open
            )
        }

    private fun absWave(index: Int): Double = kotlin.math.abs(sin(index * 0.33))
}
