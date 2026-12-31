package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test
import kotlin.math.sin

class AtlasAutoStrategySelectorTest {
    @Test
    fun pureRegimeClassificationDoesNotSelectOrEvaluateAnEngine() {
        val bars = (0 until 70).map { index ->
            val close = 1.0 + index * 0.001 + sin(index * 0.42) * 0.0002
            val open = close - 0.00015
            VisualCandle(
                x = index,
                open = open,
                high = maxOf(open, close) + 0.00015,
                low = minOf(open, close) - 0.00015,
                close = close,
                bullish = true
            )
        }
        val state = IndependentMarketRegimeClassifier.classify(
            bars, forming = null, selectCandidate = false
        )
        assertNull(state.strategyName)
        assertNotNull(state.regime)
    }

    @Test
    fun autoRankingUsesCurrentSetupScoreWhenPairHistoryIsUnavailable() {
        val selected = StrategyPerformanceRanking.selectBest(
            candidates = listOf(
                StrategyPerformanceRanking.CandidateScore("Lower setup", 66),
                StrategyPerformanceRanking.CandidateScore("Higher setup", 81)
            ),
            marketRegime = "TREND",
            context = null,
            pair = ""
        )
        assertNotNull(selected)
        assertEquals("Higher setup", selected!!.strategyName)
        assertEquals(0, selected.samples)
    }

    @Test
    fun rankingIncludesTheHistoricalSampleCountInItsSelectionResult() {
        val selected = StrategyPerformanceRanking.selectBest(
            candidates = listOf(
                StrategyPerformanceRanking.CandidateScore("Single engine", 78)
            ),
            marketRegime = "RANGE",
            context = null,
            pair = "غير محدد"
        )
        assertEquals(0, selected!!.samples)
        assertEquals(50.0, selected.historyScore, 0.0001)
    }
}
