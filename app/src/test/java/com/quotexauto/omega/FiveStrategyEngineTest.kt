package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FiveStrategyEngineTest {
    private fun flat(count: Int): MutableList<MarketCandle> =
        MutableList(count) { MarketCandle(100.0, 100.20, 99.80, 100.0) }

    @Test
    fun catalogueContainsTheFifteenRequestedStrategies() {
        assertEquals(
            listOf(
                "Trend Following + Pullback",
                "Support & Resistance Rejection",
                "False Breakout / Liquidity Sweep",
                "Bollinger Bands Squeeze",
                "Multi-Timeframe Analysis",
                "Range Mean Reversion",
                "Momentum Breakout",
                "RSI Divergence Reversal",
                "Stochastic Oscillator Reversal",
                "MACD Momentum Shift",
                "Ichimoku Cloud Structure",
                "Parabolic SAR Trend Flip",
                "Donchian Channel Breakout",
                "Keltner Channel Breakout",
                "Heikin-Ashi Trend Transition"
            ),
            FiveStrategyCoordinator.STRATEGY_NAMES
        )
    }

    @Test
    fun insufficientHistoryNeverProducesASignal() {
        val result = FiveStrategyCoordinator.evaluate(flat(29))
        assertEquals(SignalDirection.WAIT, result.direction)
        assertEquals(MarketRegime.INSUFFICIENT, result.regime)
    }

    @Test
    fun invalidOhlcDataIsRejected() {
        val candles = flat(80)
        candles[candles.lastIndex] = MarketCandle(100.0, 99.0, 101.0, 100.0)
        val result = FiveStrategyCoordinator.evaluate(candles)
        assertEquals(SignalDirection.WAIT, result.direction)
        assertEquals(MarketRegime.UNSTABLE, result.regime)
    }

    @Test
    fun flatMarketDoesNotForceAnEntry() {
        val result = FiveStrategyCoordinator.evaluate(flat(100))
        assertEquals(SignalDirection.WAIT, result.direction)
        assertFalse(result.hasSignal)
    }

    @Test
    fun falseBreakoutRejectsAnIntrabarHighThatClosesBackBelowResistance() {
        val candles = flat(70)
        candles += MarketCandle(100.08, 100.72, 99.98, 100.04)
        val result = FalseBreakoutEngine.evaluatePattern(
            candles, FalseBreakoutPattern.SWING_FAILURE
        )
        assertNotNull(result)
        assertEquals(SignalDirection.PUT, result!!.direction)
        assertEquals("False Breakout / Liquidity Sweep", result.strategyName)
    }

    @Test
    fun supportRejectionIsDetectedAsItsOwnIndependentPattern() {
        val candles = flat(70)
        candles += MarketCandle(99.70, 100.00, 99.30, 99.95)
        val result = SupportResistanceEngine.evaluatePattern(
            candles, SupportResistancePattern.SWING_LEVEL_REJECTION
        )
        assertNotNull(result)
        assertEquals(SignalDirection.CALL, result!!.direction)
    }

    @Test
    fun multiTimeframeEngineDoesNotInventMissingHigherTimeframeCandles() {
        val result = MultiTimeframeEngine.evaluate(flat(74))
        assertEquals(SignalDirection.WAIT, result.direction)
        assertTrue(result.reason.contains("75"))
    }
}
