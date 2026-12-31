package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class IndependentMarketStrategyRouterTest {
    @Test
    fun trendingMarketSelectsOnlyOneIndependentTrendStrategy() {
        val bars = trendBars()
        val state = IndependentMarketRegimeClassifier.classify(bars)
        assertEquals(IndependentMarketRegime.TREND, state.regime)
        assertTrue(
            state.strategyName == MovingAverageOnlyStrategy.NAME ||
                state.strategyName == M1AlligatorStrategy.STRATEGY_NAME ||
                IndependentStrategyPack50.isKnownStrategy(state.strategyName.orEmpty())
        )
        val decision = route(bars)
        assertEquals(state.strategyName, decision.strategyName)
        assertEquals("اتجاه واضح", decision.marketRegime)
    }

    @Test
    fun matureTrendDoesNotLockAlligatorWhenItsClosedSetupIsMissing() {
        val bars = (0 until 60).map { i ->
            val close = 100.0 + i * 0.10
            val open = close - 0.04
            VisualCandle(i * 20, open, close + 0.08, open - 0.08, close, true)
        }
        val alligatorCandidate = M1AlligatorStrategy.evaluate(bars).signal
        assertTrue(alligatorCandidate != "UP" && alligatorCandidate != "DOWN")

        val state = IndependentMarketRegimeClassifier.classify(bars)
        assertEquals(IndependentMarketRegime.TREND, state.regime)
        assertTrue(state.strategyName != M1AlligatorStrategy.STRATEGY_NAME)
        assertTrue(
            state.strategyName == MovingAverageOnlyStrategy.NAME ||
                IndependentStrategyPack50.isKnownStrategy(state.strategyName.orEmpty())
        )
        val decision = route(bars)
        assertEquals(state.strategyName, decision.strategyName)
    }

    @Test
    fun rangingMarketSelectsOnlyBollingerStrategy() {
        val bars = rangeBars()
        val state = IndependentMarketRegimeClassifier.classify(bars)
        assertEquals(IndependentMarketRegime.RANGE, state.regime)
        assertTrue(
            state.strategyName == BollingerBandsOnlyStrategy.NAME ||
                IndependentStrategyPack50.isKnownStrategy(state.strategyName.orEmpty())
        )
        val decision = route(bars)
        assertEquals(state.strategyName, decision.strategyName)
        assertEquals("سوق عرضي", decision.marketRegime)
    }

    @Test
    fun extremeCandleDisablesBothStrategies() {
        val bars = rangeBars().toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = last.copy(open = 100.0, high = 101.0, low = 99.0, close = 100.2)
        val state = IndependentMarketRegimeClassifier.classify(bars)
        assertEquals(IndependentMarketRegime.HIGH_VOLATILITY, state.regime)
        assertNull(state.strategyName)
        assertEquals("SCAN", route(bars).signal)
    }

    @Test
    fun keepsOneEngineSelectedBeforeTheFormingCandleConfirmsIt() {
        val bars = rangeBars()
        val last = bars.last()
        val forming = VisualCandle(
            last.x + 20, last.close, last.close + 0.05,
            last.close - 0.05, last.close, true
        )
        val state = IndependentMarketRegimeClassifier.classify(bars, forming)
        assertEquals(IndependentMarketRegime.RANGE, state.regime)
        assertTrue(state.strategyName != null)

        val decision = route(bars, forming)
        assertEquals(state.strategyName, decision.strategyName)
        assertEquals("SCAN", decision.signal)
    }

    @Test
    fun previewScoresTheFormingCandleButNeverPublishesItAsAnEntry() {
        val bars = (0 until 60).map { i ->
            val close = 100.0 + i * 0.10
            val open = close - 0.02
            VisualCandle(i * 20, open, close + 0.06, open - 0.06, close, true)
        }
        val last = bars.last()
        val forming = VisualCandle(
            1200, last.close, last.close + 0.20,
            last.close - 0.02, last.close + 0.18, true
        )
        val selected = MarketStrategyState(
            regime = IndependentMarketRegime.TREND,
            strategyName = "Supertrend ATR Continuation",
            efficiencyRatio = 0.90,
            displacementAtr = 1.20,
            volatilityRatio = 0.80
        )

        val preview = IndependentMarketStrategyRouter.preview(
            visibleClosedCandles = bars,
            selectedState = selected,
            selectionLocked = false,
            formingCandle = forming
        )

        assertEquals("SCAN", preview.signal)
        assertTrue(preview.strengthScore > 0)
        assertTrue(preview.reason.contains("توقع مبدئي غير مقفل"))
        assertTrue(preview.strategyConsensus.contains("UP"))
    }

    @Test
    fun shortHistoryCannotSelectAnEngine() {
        val state = IndependentMarketRegimeClassifier.classify(trendBars().take(15))
        assertEquals(IndependentMarketRegime.INSUFFICIENT_DATA, state.regime)
        assertNull(state.strategyName)
    }

    @Test
    fun moderateChoppyDriftDoesNotRemainInTheTransitionalDeadZone() {
        val bars = (0 until 60).map { i ->
            val close = 100.0 + i * 0.015 + sin(i * 1.1) * 0.10
            val open = if (i == 0) close else 100.0 + (i - 1) * 0.015 + sin((i - 1) * 1.1) * 0.10
            VisualCandle(
                i * 20,
                open,
                max(open, close) + 0.05,
                min(open, close) - 0.05,
                close,
                close >= open
            )
        }
        val state = IndependentMarketRegimeClassifier.classify(bars)
        assertEquals(IndependentMarketRegime.RANGE, state.regime)
        assertTrue(state.strategyName == BollingerBandsOnlyStrategy.NAME ||
            IndependentStrategyPack50.isKnownStrategy(state.strategyName.orEmpty()))
        assertEquals(state.strategyName, route(bars).strategyName)
    }

    private fun route(bars: List<VisualCandle>, forming: VisualCandle? = null) =
        IndependentMarketStrategyRouter.evaluate(
            visibleClosedCandles = bars,
            formingCandle = forming,
            tuningForSetup = { BollingerMaAdaptiveLearner.Tuning(72, 0.22, 0.36, 1.8, 0, null) },
            diagnosticBase = IndicatorDecision(
                signal = "SCAN", rsi = null, emaTrend = "غير محسوم",
                macdTrend = "غير مستخدم", reason = "", closedCandles = bars.size
            )
        )

    private fun trendBars(): List<VisualCandle> = (0 until 60).map { i ->
        val close = 100.0 + i * 0.10
        val open = close - 0.04
        VisualCandle(i * 20, open, close + 0.08, open - 0.08, close, true)
    }

    private fun rangeBars(): List<VisualCandle> = (0 until 60).map { i ->
        val close = 100.0 + sin(i * 0.8) * 0.04
        val open = 100.0 + sin((i - 1) * 0.8) * 0.04
        VisualCandle(
            i * 20, open, max(open, close) + 0.07, min(open, close) - 0.07,
            close, close >= open
        )
    }
}
