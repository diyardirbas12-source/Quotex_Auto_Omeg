package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyEngineTest {
    @Test
    fun exactlyTwoStrategiesAreEnabled() {
        assertEquals(
            listOf(
                StrategyEngine.TREND_PULLBACK,
                StrategyEngine.RANGE_REVERSAL
            ),
            StrategyEngine.activeStrategies
        )
        assertEquals(2, StrategyEngine.activeStrategies.size)
    }

    @Test
    fun bothStrategiesWaitForFiftyClosedCandles() {
        val closes = (0 until 49).map { 100.0 + it * 0.2 }
        val result = StrategyEngine.evaluate(closes, emptyList())

        assertEquals("WAIT", result.signal)
        assertEquals("الاستراتيجيتان بانتظار البيانات", result.strategyName)
        assertTrue(result.reason.contains("50"))
    }

    @Test
    fun extendedOneWayMoveIsNotChasedAsAnEntry() {
        val closes = (0..100).map { 100.0 + it * 0.4 }
        val result = StrategyEngine.evaluate(closes, emptyList())

        assertEquals("WAIT", result.signal)
        assertTrue(
            result.strategyName == "مراقبة الاستراتيجيتين المختارتين" ||
                result.strategyName == StrategyEngine.TREND_PULLBACK ||
                result.strategyName == StrategyEngine.RANGE_REVERSAL
        )
    }

    @Test
    fun outputIsRestrictedToUpDownOrWait() {
        val closes = (0..120).map { index ->
            100.0 + index * 0.12 + kotlin.math.sin(index * 0.7) * 0.8
        }
        val result = StrategyEngine.evaluate(closes, emptyList())
        assertTrue(result.signal in setOf("UP", "DOWN", "WAIT"))
    }
}
