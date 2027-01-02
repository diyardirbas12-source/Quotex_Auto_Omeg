package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class SevenStrategyRoutingTest {
    private fun rangeCandles(count: Int = 90): MutableList<MarketCandle> =
        (0 until count).map { i ->
            val close = 100.0 + sin(i * 0.83) * 0.42
            val open = 100.0 + sin((i - 1) * 0.83) * 0.42
            MarketCandle(
                open,
                maxOf(open, close) + 0.16,
                minOf(open, close) - 0.16,
                close
            )
        }.toMutableList()

    private fun flatCandles(count: Int = 75): MutableList<MarketCandle> =
        MutableList(count) { MarketCandle(100.0, 100.20, 99.80, 100.0) }

    @Test
    fun rangeClassifierSelectsRangeEngineOnly() {
        val candles = rangeCandles()
        assertEquals(MarketRegime.RANGE, MarketRegimeClassifier.classify(candles))
        val decision = FiveStrategyCoordinator.evaluate(candles)
        assertEquals("Range Mean Reversion", decision.strategyName)
        assertEquals(SignalDirection.WAIT, decision.direction)
    }

    @Test
    fun rangeLowerEdgeRejectionIsDetectedIndependently() {
        val candles = rangeCandles()
        val support = candles.takeLast(40).minOf { it.low }
        val atr = PriceMath.atr(candles)
        val last = MarketCandle(
            open = support + atr * 0.18,
            high = support + atr * 0.70,
            low = support - atr * 0.01,
            close = support + atr * 0.48
        )
        candles += last
        val result = RangeMeanReversionEngine.evaluatePattern(
            candles, RangeMeanReversionPattern.LOWER_EDGE_REJECTION
        )
        assertNotNull(result)
        assertEquals(SignalDirection.CALL, result!!.direction)
        assertEquals("Range Mean Reversion", result.strategyName)
    }

    @Test
    fun momentumBreakoutPatternIsDetectedWithoutCallingOtherEngines() {
        val candles = flatCandles()
        candles += MarketCandle(100.00, 101.25, 99.98, 101.15)
        val result = MomentumBreakoutEngine.evaluatePattern(
            candles, MomentumBreakoutPattern.RANGE_EXPANSION_BREAKOUT
        )
        assertNotNull(result)
        assertEquals(SignalDirection.CALL, result!!.direction)
        assertEquals("Momentum Breakout", result.strategyName)
        assertEquals(MarketRegime.MOMENTUM_BREAKOUT, MarketRegimeClassifier.classify(candles))
    }

    @Test
    fun threeCandleImpulsePatternIsReachableThroughRegimeRouting() {
        val candles = flatCandles(80)
        candles += MarketCandle(100.00, 100.42, 99.98, 100.35)
        candles += MarketCandle(100.35, 100.82, 100.30, 100.75)
        candles += MarketCandle(100.75, 101.38, 100.70, 101.30)
        assertEquals(MarketRegime.MOMENTUM_BREAKOUT, MarketRegimeClassifier.classify(candles))
        val pattern = MomentumBreakoutEngine.evaluatePattern(
            candles, MomentumBreakoutPattern.THREE_CANDLE_IMPULSE
        )
        assertNotNull(pattern)
        assertEquals(SignalDirection.CALL, pattern!!.direction)
        val routed = FiveStrategyCoordinator.evaluate(candles)
        assertEquals("Momentum Breakout", routed.strategyName)
        assertEquals(SignalDirection.CALL, routed.direction)
    }

    @Test
    fun failedRangeBreakIsRoutedToRangeEngineBeforeGeneralSweepEngine() {
        val candles = rangeCandles()
        val rangeHigh = candles.takeLast(40).maxOf { it.high }
        val atr = PriceMath.atr(candles)
        candles += MarketCandle(
            open = rangeHigh + atr * 0.05,
            high = rangeHigh + atr * 0.18,
            low = rangeHigh - atr * 0.20,
            close = rangeHigh - atr * 0.10
        )
        assertEquals(MarketRegime.RANGE, MarketRegimeClassifier.classify(candles))
        val pattern = RangeMeanReversionEngine.evaluatePattern(
            candles, RangeMeanReversionPattern.FAILED_RANGE_BREAK
        )
        assertNotNull(pattern)
        assertEquals(SignalDirection.PUT, pattern!!.direction)
        val routed = FiveStrategyCoordinator.evaluate(candles)
        assertEquals("Range Mean Reversion", routed.strategyName)
    }

    @Test
    fun pauseContinuationIsReachableThroughMomentumRegimeRouting() {
        val candles = flatCandles(80)
        candles += MarketCandle(100.00, 100.24, 99.98, 100.02)
        candles += MarketCandle(100.02, 100.25, 100.00, 100.04)
        candles += MarketCandle(100.04, 101.30, 100.00, 101.20)
        assertEquals(MarketRegime.MOMENTUM_BREAKOUT, MarketRegimeClassifier.classify(candles))
        val routed = FiveStrategyCoordinator.evaluate(candles)
        assertEquals("Momentum Breakout", routed.strategyName)
        assertEquals(SignalDirection.CALL, routed.direction)
    }

    @Test
    fun chosenEngineWaitDoesNotFallThroughToAnotherEngine() {
        val candles = rangeCandles()
        assertEquals(MarketRegime.RANGE, MarketRegimeClassifier.classify(candles))
        val result = FiveStrategyCoordinator.evaluate(candles)
        assertEquals("Range Mean Reversion", result.strategyName)
        assertEquals(MarketRegime.RANGE, result.regime)
        assertEquals(SignalDirection.WAIT, result.direction)
    }

    @Test
    fun momentumEngineCanEvaluateWithThirtyClosedCandles() {
        val candles = flatCandles(30)
        candles += MarketCandle(100.00, 101.25, 99.98, 101.15)
        assertEquals(MarketRegime.MOMENTUM_BREAKOUT, MarketRegimeClassifier.classify(candles))
        val decision = FiveStrategyCoordinator.evaluate(candles)
        assertEquals("Momentum Breakout", decision.strategyName)
        assertEquals(SignalDirection.CALL, decision.direction)
    }

    @Test
    fun rangeEngineCanClassifyWithFortyClosedCandles() {
        val candles = rangeCandles(40)
        assertTrue(RangeMeanReversionEngine.isRangeMarket(candles))
        assertEquals(MarketRegime.RANGE, MarketRegimeClassifier.classify(candles))
    }

    @Test
    fun bearishMomentumBreakoutRetestWorksWithThirtyTwoCandles() {
        val candles = flatCandles(30)
        // Close below the preceding 20-bar support, then retest that level from underneath.
        candles += MarketCandle(100.00, 100.02, 98.75, 98.85)
        candles += MarketCandle(99.00, 99.75, 98.80, 98.90)
        assertEquals(MarketRegime.MOMENTUM_BREAKOUT, MarketRegimeClassifier.classify(candles))
        val pattern = MomentumBreakoutEngine.evaluatePattern(
            candles, MomentumBreakoutPattern.BREAKOUT_RETEST
        )
        assertNotNull(pattern)
        assertEquals(SignalDirection.PUT, pattern!!.direction)
        val routed = FiveStrategyCoordinator.evaluate(candles)
        assertEquals("Momentum Breakout", routed.strategyName)
        assertEquals(SignalDirection.PUT, routed.direction)
    }

    @Test
    fun newEnginesRejectInsufficientOrInvalidHistory() {
        val short = flatCandles(40)
        assertNull(RangeMeanReversionEngine.evaluatePattern(
            short, RangeMeanReversionPattern.LOWER_EDGE_REJECTION
        ))
        assertNull(MomentumBreakoutEngine.evaluatePattern(
            short, MomentumBreakoutPattern.RANGE_EXPANSION_BREAKOUT
        ))
        val invalid = MutableList(80) { MarketCandle(100.0, 99.0, 101.0, 100.0) }
        assertEquals(MarketRegime.UNSTABLE, MarketRegimeClassifier.classify(invalid))
    }
}
