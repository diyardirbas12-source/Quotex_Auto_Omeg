package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoMinuteTrendConfirmationTest {
    private fun candle(x: Int, open: Double, high: Double, low: Double, close: Double) =
        VisualCandle(x, open, high, low, close, close > open)

    @Test
    fun confirmsClearTwoMinuteUpwardDisplacement() {
        val result = TwoMinuteTrendConfirmation.evaluate(
            listOf(candle(0, 40.0, 42.0, 39.0, 41.0), candle(1, 41.0, 44.0, 40.0, 43.0))
        )
        assertTrue(result.supports("UP"))
        assertFalse(result.supports("DOWN"))
    }

    @Test
    fun confirmsClearTwoMinuteDownwardDisplacement() {
        val result = TwoMinuteTrendConfirmation.evaluate(
            listOf(candle(0, 43.0, 44.0, 41.0, 42.0), candle(1, 42.0, 43.0, 39.0, 40.0))
        )
        assertTrue(result.supports("DOWN"))
        assertFalse(result.supports("UP"))
    }

    @Test
    fun rejectsFlatOrConflictingTwoMinuteMovement() {
        val result = TwoMinuteTrendConfirmation.evaluate(
            listOf(candle(0, 40.0, 42.0, 39.0, 40.2), candle(1, 40.2, 42.0, 39.0, 40.1))
        )
        assertFalse(result.supports("UP"))
        assertFalse(result.supports("DOWN"))
    }

    @Test
    fun rejectsStrongLatestCounterCandle() {
        val result = TwoMinuteTrendConfirmation.evaluate(
            listOf(candle(0, 40.0, 43.5, 39.5, 43.0), candle(1, 43.0, 43.2, 41.0, 41.5))
        )
        assertFalse(result.supports("UP"))
    }

    @Test
    fun rejectsInsufficientOrInvalidHistory() {
        val one = TwoMinuteTrendConfirmation.evaluate(
            listOf(candle(0, 40.0, 42.0, 39.0, 41.0))
        )
        val invalid = TwoMinuteTrendConfirmation.evaluate(
            listOf(candle(0, 40.0, 42.0, 39.0, 41.0), VisualCandle(1, 41.0, 40.0, 42.0, 43.0, true))
        )
        assertFalse(one.supports("UP"))
        assertFalse(invalid.supports("UP"))
    }
}
