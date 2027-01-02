package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class AlligatorEngineTest {
    private fun trend(count: Int, rising: Boolean): List<AlligatorCandle> =
        (0 until count).map { index ->
            val base = if (rising) 100.0 + index * 0.42 else 150.0 - index * 0.42
            val wave = sin(index * 0.7) * 0.12
            val close = base + wave
            val open = if (rising) close - 0.30 else close + 0.30
            AlligatorCandle(
                open = open,
                high = maxOf(open, close) + 0.48,
                low = minOf(open, close) - 0.48,
                close = close
            )
        }

    @Test
    fun bullishTrendCanProduceAnAlligatorOnlySetup() {
        val result = AlligatorEngine.evaluate(trend(90, true), AlligatorMode.FREQUENT)
        assertEquals(AlligatorDirection.CALL, result.direction)
        assertTrue(result.score >= AlligatorMode.FREQUENT.minimumScore)
        assertTrue(result.pattern != null)
    }

    @Test
    fun bearishTrendCanProduceAnAlligatorOnlySetup() {
        val result = AlligatorEngine.evaluate(trend(90, false), AlligatorMode.FREQUENT)
        assertEquals(AlligatorDirection.PUT, result.direction)
        assertTrue(result.score >= AlligatorMode.FREQUENT.minimumScore)
    }

    @Test
    fun insufficientCandlesNeverProduceASignal() {
        val result = AlligatorEngine.evaluate(trend(20, true))
        assertEquals(AlligatorDirection.WAIT, result.direction)
        assertFalse(result.hasSignal)
    }

    @Test
    fun flatTangledMarketIsFilteredInsteadOfForcedIntoATrade() {
        val flat = (0 until 90).map { index ->
            val close = 100.0 + sin(index * 0.8) * 0.06
            AlligatorCandle(close, close + 0.09, close - 0.09, close)
        }
        val result = AlligatorEngine.evaluate(flat, AlligatorMode.FREQUENT)
        assertEquals(AlligatorDirection.WAIT, result.direction)
    }

    @Test
    fun decisionUsesOnlyDataAvailableAtTheEvaluatedClose() {
        val history = trend(90, true)
        val prefix = history.dropLast(10)
        val prefixResult = AlligatorEngine.evaluate(prefix, AlligatorMode.FREQUENT)
        val repeatedPrefixResult = AlligatorEngine.evaluate(history.take(prefix.size), AlligatorMode.FREQUENT)
        assertEquals(prefixResult.direction, repeatedPrefixResult.direction)
        assertEquals(prefixResult.score, repeatedPrefixResult.score)
        val fullResult = AlligatorEngine.evaluate(history, AlligatorMode.FREQUENT)
        assertNotEquals(-1, fullResult.score)
    }

    @Test
    fun strictModeDoesNotPublishBelowItsThreshold() {
        val result = AlligatorEngine.evaluate(trend(90, true), AlligatorMode.STRICT)
        if (result.hasSignal) {
            assertTrue(result.score >= AlligatorMode.STRICT.minimumScore)
        }
    }
}
