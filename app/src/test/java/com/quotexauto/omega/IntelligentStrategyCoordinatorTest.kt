package com.quotexauto.omega

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class IntelligentStrategyCoordinatorTest {
    @Test
    fun identifiesStrongUptrendFromClosedBarsOnly() {
        val reading = MarketRegimeEngine.classify(trendBars(up = true))
        assertEquals(IntelligentMarketRegime.STRONG_UPTREND, reading.regime)
        assertEquals("UP", reading.trendDirection)
    }

    @Test
    fun identifiesStrongDowntrendFromClosedBarsOnly() {
        val reading = MarketRegimeEngine.classify(trendBars(up = false))
        assertEquals(IntelligentMarketRegime.STRONG_DOWNTREND, reading.regime)
        assertEquals("DOWN", reading.trendDirection)
    }

    @Test
    fun identifiesSidewaysMarket() {
        val reading = MarketRegimeEngine.classify(rangeBars())
        assertEquals(IntelligentMarketRegime.SIDEWAYS, reading.regime)
    }

    @Test
    fun rejectsInsufficientAndMalformedHistory() {
        assertEquals(
            IntelligentMarketRegime.INSUFFICIENT_DATA,
            MarketRegimeEngine.classify(trendBars(true).take(20)).regime
        )
        val malformed = trendBars(true).toMutableList()
        malformed[50] = malformed[50].copy(high = malformed[50].low - 1.0)
        assertEquals(IntelligentMarketRegime.INSUFFICIENT_DATA, MarketRegimeEngine.classify(malformed).regime)
    }

    @Test
    fun regimeHysteresisRequiresTwoReadsAndDoesNotFlipOnOneTransientRead() {
        val hysteresis = MarketRegimeHysteresis(2)
        val up = MarketRegimeEngine.classify(trendBars(true))
        val down = MarketRegimeEngine.classify(trendBars(false))
        assertFalse(hysteresis.observe(up).stable)
        assertTrue(hysteresis.observe(up).stable)
        assertFalse(hysteresis.observe(down).stable)
        assertEquals(IntelligentMarketRegime.STRONG_UPTREND, hysteresis.observe(up).reading.regime)
        assertTrue(hysteresis.observe(up).stable)
    }

    @Test
    fun coordinatorUsesOnlyTheFourCoreEngines() {
        val up = trendBars(true)
        val coordinator = IntelligentStrategyCoordinator()
        val base = baseDecision(up.size)
        val tuning: (String) -> BollingerMaAdaptiveLearner.Tuning = {
            BollingerMaAdaptiveLearner.Tuning(60, 0.10, 0.45, 2.45, 0, null)
        }
        val first = coordinator.evaluate(100, up, null, tuning, base)
        assertFalse(first.stable)
        val second = coordinator.evaluate(100, up, null, tuning, base)
        val strategy = second.strategy
        assertTrue(strategy == CoreStrategy.ALLIGATOR || strategy == CoreStrategy.MOVING_AVERAGE)
    }

    @Test
    fun scoreIsBoundedAndNotRepresentedAsProbability() {
        val reading = MarketRegimeEngine.classify(trendBars(true))
        val decision = baseDecision(60).copy(signal = "UP", strengthScore = 82)
        val result = SignalScoringEngine.evaluate(
            decision, reading, trendBars(true), null, 2, 2, CoreStrategy.MOVING_AVERAGE
        )
        assertTrue(result.finalScore in 0..100)
        assertEquals(82, result.ruleScore)
    }

    @Test
    fun priceActionDoesNotInventDirectionWithoutPattern() {
        val closed = rangeBars()
        val last = closed.last()
        val trigger = VisualCandle(last.x + 1, 100.0, 100.03, 99.97, 100.0, true)
        val result = CorePriceActionStrategy.evaluate(closed, trigger, baseDecision(closed.size))
        assertEquals("SCAN", result.signal)
    }

    private fun baseDecision(count: Int) = IndicatorDecision(
        signal = "SCAN", rsi = null, emaTrend = "unresolved", macdTrend = "unused",
        reason = "", closedCandles = count
    )

    private fun trendBars(up: Boolean): List<VisualCandle> = (0 until 70).map { i ->
        val close = if (up) 100.0 + i * 0.12 else 110.0 - i * 0.12
        val open = if (up) close - 0.035 else close + 0.035
        VisualCandle(
            x = i * 10, open = open,
            high = max(open, close) + 0.045,
            low = min(open, close) - 0.045,
            close = close, bullish = close >= open
        )
    }

    private fun rangeBars(): List<VisualCandle> = (0 until 70).map { i ->
        val close = 100.0 + sin(i * 0.8) * 0.035
        val open = 100.0 + sin((i - 1) * 0.8) * 0.035
        VisualCandle(
            x = i * 10, open = open,
            high = max(open, close) + 0.07,
            low = min(open, close) - 0.07,
            close = close, bullish = close >= open
        )
    }
}
