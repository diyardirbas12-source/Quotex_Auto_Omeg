package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class AutoAdaptiveTenMarketClassifierTest {
    @Test
    fun autoPoolContainsExactlyTenIndependentIdsAndEveryOneHasARegime() {
        assertEquals(10, AutoAdaptiveTenStrategyRegistry.ENGINE_COUNT)
        assertEquals(10, AutoAdaptiveTenStrategyRegistry.allIds.size)
        assertEquals(10, AutoAdaptiveTenStrategyRegistry.allIds.toSet().size)

        val routed = AutoAdaptiveTenRegime.values()
            .flatMap { AutoAdaptiveTenStrategyRegistry.candidateIdsFor(it) }
            .toSet()
        assertEquals(AutoAdaptiveTenStrategyRegistry.allIds.toSet(), routed)
    }

    @Test
    fun trendAndRangeHaveDisjointIndependentStrategyPools() {
        val trend = AutoAdaptiveTenStrategyRegistry.candidateIdsFor(AutoAdaptiveTenRegime.UPTREND).toSet()
        val range = AutoAdaptiveTenStrategyRegistry.candidateIdsFor(AutoAdaptiveTenRegime.RANGE).toSet()
        assertTrue(trend.contains("MOVING_AVERAGE"))
        assertTrue(trend.contains("SUPERTREND"))
        assertTrue(trend.contains("ALLIGATOR"))
        assertTrue(range.contains("BOLLINGER"))
        assertTrue(range.contains("R01"))
        assertTrue(range.contains("R07"))
        assertTrue(trend.intersect(range).isEmpty())
    }

    @Test
    fun breakoutAndFalseBreakoutUseDifferentEngines() {
        assertEquals(
            listOf("B02", "B07"),
            AutoAdaptiveTenStrategyRegistry.candidateIdsFor(AutoAdaptiveTenRegime.TRUE_BREAKOUT)
        )
        assertEquals(
            listOf("V06"),
            AutoAdaptiveTenStrategyRegistry.candidateIdsFor(AutoAdaptiveTenRegime.FALSE_BREAKOUT)
        )
    }

    @Test
    fun abnormalVolatilityAndWeakVolatilityDoNotForceAnEntryStrategy() {
        assertTrue(
            AutoAdaptiveTenStrategyRegistry.candidateIdsFor(
                AutoAdaptiveTenRegime.ABNORMAL_VOLATILITY
            ).isEmpty()
        )
        assertTrue(
            AutoAdaptiveTenStrategyRegistry.candidateIdsFor(
                AutoAdaptiveTenRegime.LOW_VOLATILITY
            ).isEmpty()
        )
    }

    @Test
    fun classifierRejectsInsufficientHistory() {
        assertEquals(
            AutoAdaptiveTenRegime.INSUFFICIENT_DATA,
            AutoAdaptiveTenMarketClassifier.classify(trendBars().take(30)).regime
        )
    }

    @Test
    fun liveBearishImpulsePromotesRangeToMomentumAndRoutesTrendEngines() {
        val bars = rangeBars()
        val open = bars.last().close
        val forming = candle(
            index = bars.last().x + 1,
            open = open,
            high = open + 0.000015,
            low = open - 0.000195,
            close = open - 0.000180
        )

        val state = AutoAdaptiveTenMarketClassifier.classify(bars, forming)

        assertEquals(AutoAdaptiveTenRegime.STRONG_MOMENTUM, state.regime)
        assertEquals("DOWN", state.liveDirection)
        assertTrue(state.liveBodyAtr >= 0.35)
        assertTrue(state.liveBodyRatio >= 0.50)
        assertTrue(
            AutoAdaptiveTenStrategyRegistry.candidateIdsFor(state.regime).contains("MACD_HISTOGRAM")
        )
        assertTrue(
            AutoAdaptiveTenStrategyRegistry.candidateIdsFor(state.regime).contains("SUPERTREND")
        )
    }

    @Test
    fun weakFormingCandleDoesNotPromoteRangeToMomentum() {
        val bars = rangeBars()
        val open = bars.last().close
        val forming = candle(
            index = bars.last().x + 1,
            open = open,
            high = open + 0.00003,
            low = open - 0.00003,
            close = open + 0.00001
        )

        val state = AutoAdaptiveTenMarketClassifier.classify(bars, forming)

        assertEquals(AutoAdaptiveTenRegime.RANGE, state.regime)
        assertTrue(state.liveBodyRatio < 0.50)
    }

    @Test
    fun liveExtremeExpansionIsBlockedAsAbnormalVolatility() {
        val bars = rangeBars()
        val open = bars.last().close
        val forming = candle(
            index = bars.last().x + 1,
            open = open,
            high = open + 0.0012,
            low = open - 0.0012,
            close = open - 0.0010
        )

        val state = AutoAdaptiveTenMarketClassifier.classify(bars, forming)

        assertEquals(AutoAdaptiveTenRegime.ABNORMAL_VOLATILITY, state.regime)
        assertTrue(
            AutoAdaptiveTenStrategyRegistry.candidateIdsFor(state.regime).isEmpty()
        )
    }

    @Test
    fun classifierRecognizesSmoothUptrend() {
        assertEquals(
            AutoAdaptiveTenRegime.UPTREND,
            AutoAdaptiveTenMarketClassifier.classify(trendBars()).regime
        )
    }

    @Test
    fun classifierRecognizesRangeMarket() {
        assertEquals(
            AutoAdaptiveTenRegime.RANGE,
            AutoAdaptiveTenMarketClassifier.classify(rangeBars()).regime
        )
    }

    @Test
    fun classifierRecognizesAbnormalCandleExpansion() {
        val bars = rangeBars().dropLast(1) + candle(
            index = 69, open = 1.0, high = 1.02, low = 0.98, close = 1.017
        )
        assertEquals(
            AutoAdaptiveTenRegime.ABNORMAL_VOLATILITY,
            AutoAdaptiveTenMarketClassifier.classify(bars).regime
        )
    }

    private fun trendBars(): List<VisualCandle> = (0 until 70).map { index ->
        val close = 1.0 + index * 0.0008 + sin(index * 0.42) * 0.00012
        val open = close - 0.00015
        candle(
            index = index,
            open = open,
            high = maxOf(open, close) + 0.00015,
            low = minOf(open, close) - 0.00015,
            close = close
        )
    }

    private fun rangeBars(): List<VisualCandle> = (0 until 70).map { index ->
        val close = 1.0 + sin(index * 0.57) * 0.00022
        val open = 1.0 + sin((index - 1) * 0.57) * 0.00022
        candle(
            index = index,
            open = open,
            high = maxOf(open, close) + 0.00012,
            low = minOf(open, close) - 0.00012,
            close = close
        )
    }

    private fun candle(
        index: Int,
        open: Double,
        high: Double,
        low: Double,
        close: Double
    ) = VisualCandle(
        x = index,
        open = open,
        high = high,
        low = low,
        close = close,
        bullish = close >= open
    )
}
