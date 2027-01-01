package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class ProfessionalTradeFilterTest {
    @Test
    fun acceptsCleanTrendPullbackWhenRiskAndStructureAreReasonable() {
        val bars = risingBars(80)
        val previous = bars.last()
        val trigger = candle(
            x = 81,
            open = previous.close,
            close = previous.close + 0.025,
            high = previous.close + 0.050,
            low = previous.close - 0.025
        )
        val assessment = ProfessionalTradeFilter.evaluate(
            bars, trigger, decision("UP", "M1 Trend Pullback Continuation")
        )
        assertTrue("Expected a valid trend setup; reasons: ${assessment.reason}", assessment.accepted)
        assertTrue(assessment.setupScore >= ProfessionalTradeFilter.MIN_SETUP_SCORE)
    }

    @Test
    fun blocksLateEntryFarBeyondTheMean() {
        val bars = flatBars(80)
        val last = bars.last()
        val trigger = candle(
            x = 81,
            open = last.close + 1.15,
            close = last.close + 1.45,
            high = last.close + 1.50,
            low = last.close + 1.10
        )
        val assessment = ProfessionalTradeFilter.evaluate(
            bars, trigger, decision("UP", "EMA Trend Continuation")
        )
        assertFalse(assessment.accepted)
        assertTrue(assessment.reasons.any { it.contains("متأخر عن EMA21") })
    }

    @Test
    fun blocksDirectionAgainstAConfirmedFalseUpsideBreakout() {
        val bars = flatBars(50).toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = candle(
            x = last.x,
            open = 100.10,
            close = 100.00,
            high = 101.00,
            low = 99.90
        )
        val trigger = candle(51, 100.00, 100.08, 100.16, 99.98)
        val assessment = ProfessionalTradeFilter.evaluate(
            bars, trigger, decision("UP", "Bollinger Mean Reversion")
        )
        assertFalse(assessment.accepted)
        assertTrue(assessment.reasons.any { it.contains("اختراقًا كاذبًا") })
    }

    @Test
    fun rejectsInsufficientHistoryInsteadOfInventingASetup() {
        val assessment = ProfessionalTradeFilter.evaluate(
            flatBars(20),
            candle(21, 100.0, 100.1, 100.2, 99.9),
            decision("UP", "Test")
        )
        assertFalse(assessment.accepted)
        assertTrue(assessment.reason.contains("50 شمعة"))
    }

    private fun decision(direction: String, strategy: String) = IndicatorDecision(
        signal = direction,
        rsi = 58.0,
        emaTrend = if (direction == "UP") "صاعد" else "هابط",
        macdTrend = if (direction == "UP") "صاعد" else "هابط",
        reason = "unit test",
        closedCandles = 80,
        strengthScore = 82,
        strategyName = strategy,
        marketRegime = if (direction == "UP") "اتجاه صاعد" else "اتجاه هابط"
    )

    private fun risingBars(count: Int): List<VisualCandle> = (0 until count).map { i ->
        // Monotonic trend with no nearby opposing swing high: a clean continuation case.
        val close = 100.0 + i * 0.02
        val open = close - 0.02
        // Narrow upper wick ensures each rising close clears the prior high;
        // the lower range keeps ATR realistic without manufacturing false breakouts.
        candle(i, open, close, max(open, close) + 0.005, min(open, close) - 0.10)
    }

    private fun flatBars(count: Int): List<VisualCandle> = (0 until count).map { i ->
        val center = 100.0 + sin(i * 0.65) * 0.025
        candle(i, center - 0.005, center, center + 0.07, center - 0.07)
    }

    private fun candle(
        x: Int,
        open: Double,
        close: Double,
        high: Double,
        low: Double
    ) = VisualCandle(x, open, high, low, close, close >= open)
}
