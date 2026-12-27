package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class AdvancedMarketAnalyticsTest {
    @Test
    fun identifiesFalseUpsideBreakoutThatClosesBackInsideRange() {
        val bars = (0 until 35).map { i ->
            val center = 100.0 + sin(i * 0.8) * 0.08
            VisualCandle(i, center - 0.03, center + 0.22, center - 0.22, center, true)
        }.toMutableList()
        bars[bars.lastIndex] = VisualCandle(
            x = 35, open = 100.12, high = 101.0, low = 99.82, close = 100.04, bullish = false
        )
        val context = AdvancedMarketAnalytics.evaluate(bars)
        assertEquals("اختراق صاعد كاذب؛ إغلاق داخل النطاق", context.falseBreakout)
        assertEquals("DOWN", context.votes.firstOrNull { it.name == "Breakout" }?.direction)
    }

    @Test
    fun returnsIndependentTrendMomentumBreakoutAndLevelVotes() {
        val bars = (0 until 90).map { i ->
            val close = 100.0 + i * 0.12 + sin(i * 0.7) * 0.18
            val open = if (i == 0) close - 0.06 else 100.0 + (i - 1) * 0.12 + sin((i - 1) * 0.7) * 0.18
            VisualCandle(i, open, max(open, close) + 0.10, min(open, close) - 0.10, close, close >= open)
        }
        val context = AdvancedMarketAnalytics.evaluate(bars)
        assertEquals(4, context.votes.size)
        assertTrue(context.regime.isNotBlank())
        assertTrue(context.volatilityRatio > 0.0)
    }

    @Test
    fun clustersRepeatedSwingPivotsIntoSupportAndResistanceZones() {
        val bars = (0 until 48).map { index ->
            val low = if (index % 10 == 5) 99.0 else 99.7
            val high = if (index % 10 == 0) 101.2 else 100.5
            VisualCandle(
                x = index,
                open = 100.0,
                high = high,
                low = low,
                close = 100.1,
                bullish = true
            )
        }

        val context = AdvancedMarketAnalytics.evaluate(bars)
        val support = context.support ?: error("No support zone was detected")
        val resistance = context.resistance ?: error("No resistance zone was detected")

        assertTrue(support.touches >= 2)
        assertTrue(resistance.touches >= 2)
        assertTrue(support.lowerBound < support.price)
        assertTrue(support.upperBound > support.price)
        assertTrue(resistance.lowerBound < resistance.price)
        assertTrue(resistance.upperBound > resistance.price)
    }

    @Test
    fun strategyResultExposesMarketRegimeAndIndependentConsensus() {
        val bars = (0 until 60).map { i ->
            val close = 100.0 + i * 0.15 + sin(i * 0.8) * 0.2
            val open = if (i == 0) close - 0.08 else 100.0 + (i - 1) * 0.15 + sin((i - 1) * 0.8) * 0.2
            VisualCandle(i, open, max(open, close) + 0.12, min(open, close) - 0.12, close, close >= open)
        }
        val result = StrategyEngine.evaluate(bars.map { it.close }, bars)
        assertTrue(result.marketRegime.isNotBlank())
        assertTrue(result.strategyConsensus.contains("Trend/EMA"))
        assertTrue(result.volatilityRatio > 0.0)
    }
}
