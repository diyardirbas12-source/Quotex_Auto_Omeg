package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdditionalStrategyEnginesTest {
    private fun flat(count: Int = 100): MutableList<MarketCandle> =
        MutableList(count) { MarketCandle(100.0, 100.20, 99.80, 100.0) }

    @Test
    fun eachNewEngineHasItsOwnPatternFamilyAndRejectsFlatNoise() {
        assertEquals(4, RsiDivergencePattern.values().size)
        assertEquals(4, StochasticReversalPattern.values().size)
        assertEquals(4, MacdMomentumPattern.values().size)
        assertEquals(6, IchimokuPattern.values().size)
        assertEquals(4, ParabolicSarPattern.values().size)
        assertEquals(4, DonchianBreakoutPattern.values().size)
        assertEquals(4, KeltnerBreakoutPattern.values().size)
        assertEquals(5, HeikinAshiPattern.values().size)

        val candles = flat()
        val decisions = listOf(
            RsiDivergenceEngine.evaluate(candles),
            StochasticReversalEngine.evaluate(candles),
            MacdMomentumEngine.evaluate(candles),
            IchimokuCloudEngine.evaluate(candles),
            ParabolicSarEngine.evaluate(candles),
            DonchianChannelEngine.evaluate(candles),
            KeltnerChannelEngine.evaluate(candles),
            HeikinAshiEngine.evaluate(candles)
        )
        assertEquals(8, decisions.map { it.strategyName }.distinct().size)
        assertTrue(decisions.all { it.direction == SignalDirection.WAIT && !it.hasSignal })
    }

    @Test
    fun donchianBreakoutIsRoutedToItsSingleDedicatedEngine() {
        val candles = flat(80)
        candles += MarketCandle(
            open = 100.08,
            high = 100.27,
            low = 100.05,
            close = 100.23
        )
        assertTrue(DonchianChannelEngine.hasContext(candles))
        val regime = MarketRegimeClassifier.classify(candles)
        assertEquals(MarketRegime.DONCHIAN, regime)
        val decision = FiveStrategyCoordinator.evaluate(candles)
        assertEquals("Donchian Channel Breakout", decision.strategyName)
        assertEquals(SignalDirection.CALL, decision.direction)
    }

    @Test
    fun heikinAshiThreeBarAlignmentIsDetectedByItsOwnEngine() {
        val candles = flat(20)
        candles += MarketCandle(100.00, 100.05, 99.95, 100.00)
        candles += MarketCandle(100.00, 100.05, 99.99, 100.03)
        candles += MarketCandle(100.03, 100.08, 100.02, 100.06)
        candles += MarketCandle(100.06, 100.12, 100.05, 100.10)

        assertTrue(HeikinAshiEngine.hasContext(candles))
        val decision = HeikinAshiEngine.evaluatePattern(
            candles, HeikinAshiPattern.THREE_BAR_ALIGNMENT
        )
        assertTrue(decision != null)
        assertEquals(SignalDirection.CALL, decision!!.direction)
    }

    @Test
    fun flatMarketDoesNotForceAnyOfTheFifteenEnginesToTrade() {
        val candles = flat()
        val regime = MarketRegimeClassifier.classify(candles)
        val result = FiveStrategyCoordinator.evaluate(candles)
        assertEquals(MarketRegime.UNSTABLE, regime)
        assertEquals(regime, result.regime)
        assertEquals(SignalDirection.WAIT, result.direction)
        assertFalse(result.hasSignal)
    }
}
