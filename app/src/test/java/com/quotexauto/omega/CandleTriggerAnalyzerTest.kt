package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class CandleTriggerAnalyzerTest {
    @Test
    fun acceptsStrongBullishContinuationInTrendRegime() {
        val result = CandleTriggerAnalyzer.evaluate(
            narrowHistory(), candle(50, 50.00, 50.38, 49.98, 50.34),
            "UP", M1AdvancedStrategyMatrix.Regime.TREND
        )
        assertTrue(result.accepted)
        assertTrue(result.score >= 70)
    }

    @Test
    fun acceptsModerateDirectionalCloseInTrendRegime() {
        val result = CandleTriggerAnalyzer.evaluate(
            narrowHistory(), candle(50, 50.00, 50.30, 49.95, 50.20),
            "UP", M1AdvancedStrategyMatrix.Regime.TREND
        )
        assertTrue(result.accepted)
    }

    @Test
    fun rejectsWeakDoji() {
        val result = CandleTriggerAnalyzer.evaluate(
            narrowHistory(), candle(50, 50.00, 50.20, 49.80, 50.01),
            "UP", M1AdvancedStrategyMatrix.Regime.TREND
        )
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("دوجي"))
    }

    @Test
    fun rejectsLongOpposingUpperWickForBullishSignal() {
        val result = CandleTriggerAnalyzer.evaluate(
            narrowHistory(), candle(50, 50.00, 50.40, 50.00, 50.08),
            "UP", M1AdvancedStrategyMatrix.Regime.TREND
        )
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("ظل معاكس"))
    }

    @Test
    fun compressionRequiresCloseBeyondPriorRange() {
        val history = narrowHistory()
        val noBreak = CandleTriggerAnalyzer.evaluate(
            history, candle(50, 50.00, 50.13, 49.99, 50.10),
            "UP", M1AdvancedStrategyMatrix.Regime.COMPRESSION
        )
        val breakout = CandleTriggerAnalyzer.evaluate(
            history, candle(50, 50.05, 50.40, 50.02, 50.36),
            "UP", M1AdvancedStrategyMatrix.Regime.COMPRESSION
        )
        assertFalse(noBreak.accepted)
        assertTrue(breakout.accepted)
    }

    @Test
    fun rangeReversalMustOccurAtRangeBoundary() {
        val history = rangeHistory()
        val atSupport = CandleTriggerAnalyzer.evaluate(
            history, candle(50, 49.94, 50.04, 49.70, 50.01),
            "UP", M1AdvancedStrategyMatrix.Regime.RANGE
        )
        val inMiddle = CandleTriggerAnalyzer.evaluate(
            history, candle(50, 50.00, 50.10, 49.98, 50.07),
            "UP", M1AdvancedStrategyMatrix.Regime.RANGE
        )
        assertTrue(atSupport.accepted)
        assertFalse(inMiddle.accepted)
    }

    private fun narrowHistory(): List<VisualCandle> =
        (0 until 50).map { i ->
            val close = if (i % 2 == 0) 50.01 else 49.99
            candle(i, 50.00, 50.12, 49.88, close)
        }

    private fun rangeHistory(): List<VisualCandle> =
        (0 until 50).map { i ->
            val close = if (i % 2 == 0) 50.02 else 49.98
            candle(i, 50.00, 50.15, 49.85, close)
        }

    private fun candle(index: Int, open: Double, high: Double, low: Double, close: Double) =
        VisualCandle(index, open, max(high, max(open, close)),
            min(low, min(open, close)), close, close >= open)
}
