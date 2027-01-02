package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class FiveStrategyEngineTest {
    private fun flat(count: Int): List<AlligatorCandle> =
        (0 until count).map { AlligatorCandle(100.0, 100.18, 99.82, 100.0) }

    private fun trend(count: Int, rising: Boolean): List<AlligatorCandle> =
        (0 until count).map { i ->
            val close = (if (rising) 100.0 + i * 0.22 else 150.0 - i * 0.22) + sin(i * 0.7) * 0.12
            val open = if (rising) close - 0.30 else close + 0.30
            AlligatorCandle(open, maxOf(open, close) + 0.48, minOf(open, close) - 0.48, close)
        }

    @Test
    fun insufficientHistoryNeverProducesASignal() {
        val result = FiveStrategyCoordinator.evaluate(trend(30, true))
        assertEquals(AlligatorDirection.WAIT, result.direction)
        assertEquals(MarketRegime.INSUFFICIENT, result.regime)
    }

    @Test
    fun strongBullTrendSelectsAlligatorOnly() {
        val result = FiveStrategyCoordinator.evaluate(trend(90, true))
        assertEquals(MarketRegime.STRONG_TREND, result.regime)
        assertEquals("Williams Alligator", result.strategyName)
        assertTrue(result.direction == AlligatorDirection.CALL || result.direction == AlligatorDirection.WAIT)
    }

    @Test
    fun strongBearTrendSelectsAlligatorOnly() {
        val result = FiveStrategyCoordinator.evaluate(trend(90, false))
        assertEquals(MarketRegime.STRONG_TREND, result.regime)
        assertEquals("Williams Alligator", result.strategyName)
        assertTrue(result.direction == AlligatorDirection.PUT || result.direction == AlligatorDirection.WAIT)
    }

    @Test
    fun flatMarketIsNotForcedIntoAnyDirection() {
        val result = FiveStrategyCoordinator.evaluate(flat(80))
        assertEquals(MarketRegime.RANGE, result.regime)
        assertEquals("Bollinger Bands Reversal", result.strategyName)
        assertEquals(AlligatorDirection.WAIT, result.direction)
        assertFalse(result.hasSignal)
    }

    @Test
    fun donchianUsesOnlyPriorTwentyCandleLevels() {
        val base = (0 until 70).map { i ->
            val close = 100.0 + sin(i * 0.8) * 0.18
            AlligatorCandle(close - 0.02, close + 0.13, close - 0.13, close)
        }.toMutableList()
        base += AlligatorCandle(100.10, 100.52, 100.08, 100.48)
        assertEquals(MarketRegime.BREAKOUT, MarketRegimeClassifier.classify(base))
        val decision = DonchianBreakoutEngine.evaluate(base, AlligatorMode.FREQUENT)
        assertEquals(AlligatorDirection.CALL, decision.direction)
    }

    @Test
    fun swingSweepRequiresCloseBackInsidePriorLevel() {
        val base = (0 until 70).map { i ->
            val close = 100.0 + sin(i * 0.8) * 0.12
            AlligatorCandle(close - 0.01, close + 0.10, close - 0.10, close)
        }.toMutableList()
        base += AlligatorCandle(100.08, 100.72, 99.98, 100.04)
        assertEquals(MarketRegime.SWEEP, MarketRegimeClassifier.classify(base))
        val decision = FalseBreakoutEngine.evaluate(base, AlligatorMode.FREQUENT)
        assertEquals(AlligatorDirection.PUT, decision.direction)
    }

    @Test
    fun breakoutIsNotAcceptedWhenTheCloseReturnsInsideTheChannel() {
        val base = (0 until 70).map { i ->
            val close = 100.0 + sin(i * 0.8) * 0.18
            AlligatorCandle(close - 0.02, close + 0.13, close - 0.13, close)
        }.toMutableList()
        base += AlligatorCandle(100.10, 100.55, 100.05, 100.20)
        val decision = DonchianBreakoutEngine.evaluate(base, AlligatorMode.FREQUENT)
        assertEquals(AlligatorDirection.WAIT, decision.direction)
    }
}
