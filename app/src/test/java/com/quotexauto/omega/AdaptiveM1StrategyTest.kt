package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class AdaptiveM1StrategyTest {
    @Test
    fun requiresFiftyClosedM1Candles() {
        val result = AdaptiveM1Strategy.evaluate(risingBars(49))
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("49/50"))
    }

    @Test
    fun identifiesDirectionalTrendWithoutForcingAnEntry() {
        val result = AdaptiveM1Strategy.evaluate(risingBars(50))
        assertTrue(result.signal == "SCAN" || result.signal == "UP")
        if (result.signal == "UP") assertTrue(result.strengthScore >= AdaptiveM1Strategy.MIN_SCORE)
        assertEquals("اتجاه صاعد قوي", result.marketRegime)
        assertTrue(result.strategyConsensus.contains("آخر 4 شموع"))
    }

    @Test
    fun identifiesBearishTrendWithoutForcingAnEntry() {
        val result = AdaptiveM1Strategy.evaluate(fallingBars(50))
        assertTrue(result.signal == "SCAN" || result.signal == "DOWN")
        if (result.signal == "DOWN") assertTrue(result.strengthScore >= AdaptiveM1Strategy.MIN_SCORE)
        assertEquals("اتجاه هابط قوي", result.marketRegime)
    }

    @Test
    fun rejectsInvalidCurrentFormingCandleEvenWithFiftyClosedBars() {
        val invalid = VisualCandle(50, 50.0, 49.0, 49.0, 50.0, true)
        val result = AdaptiveM1Strategy.evaluate(risingBars(50), formingCandle = invalid)
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("الشمعة الحالية"))
    }

    @Test
    fun countsFiftyClosedBarsAndAcceptsASeparateLiveMinuteBar() {
        val forming = risingBars(51).last()
        val result = AdaptiveM1Strategy.evaluate(risingBars(50), formingCandle = forming)
        assertEquals(50, result.closedCandles)
        assertEquals("اتجاه صاعد قوي", result.marketRegime)
    }

    @Test
    fun sidewaysMarketDoesNotProduceDirectionalSignal() {
        val bars = (0 until 50).map { index ->
            VisualCandle(index, 50.0, 50.08, 49.92, 50.0, false)
        }
        val result = AdaptiveM1Strategy.evaluate(bars)
        assertEquals("SCAN", result.signal)
        assertEquals("تذبذب عرضي", result.marketRegime)
        assertEquals(0, result.strengthScore)
    }

    @Test
    fun rejectsMalformedOhlcInsteadOfGuessing() {
        val bars = risingBars(50).toMutableList()
        bars[27] = bars[27].copy(high = bars[27].low)
        val result = AdaptiveM1Strategy.evaluate(bars)
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("OHLC"))
    }

    @Test
    fun routerDescribesAllRegimeSpecificStrategyFamilies() {
        val result = AdaptiveM1Strategy.evaluate(sidewaysBars())
        assertTrue(result.strategyConsensus.contains("Alligator Trend"))
        assertTrue(result.strategyConsensus.contains("Bollinger Reversal"))
        assertTrue(result.strategyConsensus.contains("Donchian Breakout"))
        assertTrue(result.strategyConsensus.contains("Squeeze Breakout"))
        assertTrue(result.strategyConsensus.contains("EMA/MACD Momentum"))
    }

    @Test
    fun strategyUsesFourClosedBarsForMicrostructureContext() {
        val result = AdaptiveM1Strategy.evaluate(sidewaysBars())
        assertTrue(result.strategyConsensus.contains("آخر 4 شموع"))
    }

    @Test
    fun engineIsAssetIndependentAndUsesFiftyM1Bars() {
        assertEquals(50, AdaptiveM1Strategy.REQUIRED_CANDLES)
        assertTrue(AdaptiveM1Strategy.MIN_SCORE >= 80)
        assertEquals("Adaptive Multi-Strategy M1 Router", AdaptiveM1Strategy.STRATEGY_NAME)
    }

    private fun sidewaysBars(): List<VisualCandle> =
        (0 until 50).map { index ->
            val midpoint = 50.0 + if (index % 2 == 0) 0.01 else -0.01
            VisualCandle(index, midpoint, midpoint + 0.12, midpoint - 0.12, midpoint, false)
        }

    private fun risingBars(size: Int): List<VisualCandle> =
        (0 until size).map { index ->
            val close = 50.0 + index * 0.12
            val open = if (index == 0) close - 0.03 else 50.0 + (index - 1) * 0.12
            VisualCandle(
                index, open, max(open, close) + 0.08,
                min(open, close) - 0.08, close, close >= open
            )
        }

    private fun fallingBars(size: Int): List<VisualCandle> =
        (0 until size).map { index ->
            val close = 100.0 - index * 0.12
            val open = if (index == 0) close + 0.03 else 100.0 - (index - 1) * 0.12
            VisualCandle(
                index, open, max(open, close) + 0.08,
                min(open, close) - 0.08, close, close >= open
            )
        }
}
