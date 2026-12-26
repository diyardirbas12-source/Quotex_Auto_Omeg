package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class HistoricalBacktesterTest {
    @Test
    fun reservesLastThirtyPercentAsChronologicalHoldout() {
        val bars = series(60)
        val result = HistoricalBacktester.evaluate(bars)

        assertEquals(60, result.historyCandles)
        assertEquals(42, result.holdoutStart)
        assertEquals(18, result.holdoutSamples)
        assertTrue(result.predictions + result.draws + result.missed <= result.holdoutSamples)
    }

    @Test
    fun refusesToClaimValidationFromAShortChart() {
        val result = HistoricalBacktester.evaluate(series(22))
        assertEquals(22, result.historyCandles)
        assertEquals(0, result.holdoutSamples)
        assertTrue(result.accuracyPercent == null)
    }

    private fun series(size: Int): List<VisualCandle> =
        (0 until size).map { index ->
            val close = 80.0 + index * 0.16 + sin(index * 0.7) * 0.25
            val open = if (index == 0) close - 0.05 else 80.0 + (index - 1) * 0.16 + sin((index - 1) * 0.7) * 0.25
            VisualCandle(index, open, max(open, close) + 0.08, min(open, close) - 0.08, close, close >= open)
        }
}
