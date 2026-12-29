package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun evaluatesThousandsOfCandlesInsteadOfTruncatingAtOneHundredEighty() {
        val result = HistoricalBacktester.evaluate(series(1_200))
        assertEquals(1_200, result.historyCandles)
        assertEquals(840, result.holdoutStart)
        assertEquals(360, result.holdoutSamples)
        assertTrue(result.folds in 1..HistoricalBacktestResult.TARGET_FOLDS)
    }

    @Test
    fun predictionForTargetIsUnaffectedByAnyFutureCandle() {
        val original = series(100)
        val changedFuture = original.mapIndexed { index, candle ->
            if (index >= 60) candle.copy(
                open = candle.open + 40.0,
                high = candle.high + 50.0,
                low = candle.low + 35.0,
                close = candle.close + 45.0
            ) else candle
        }
        val before = HistoricalBacktester.predictUsingPastOnly(original, 60)
        val after = HistoricalBacktester.predictUsingPastOnly(changedFuture, 60)
        assertEquals(before.signal, after.signal)
        assertEquals(before.strengthScore, after.strengthScore)
        assertEquals(before.strategyName, after.strategyName)
    }

    @Test
    fun importedBacktestPreservesTheOriginalTimeframe() {
        val bars = (0 until 60).map { index ->
            val close = 1.10 + index * 0.0001
            OhlcBar(
                timestampMillis = 1_700_000_000_000L + index * 300_000L,
                open = close - 0.00005,
                high = close + 0.00008,
                low = close - 0.00009,
                close = close
            )
        }
        val result = HistoricalBacktester.evaluateImported(OhlcHistory("EUR/USD", "M5", bars))
        assertEquals("M5", result.timeframe)
        assertEquals("EUR/USD", result.asset)
    }

    @Test
    fun historicalBaselineCountsOnlyDirectionsMeetingTheLiveMinimumScore() {
        assertTrue(HistoricalBacktester.qualifiesBaselinePrediction("UP", 82))
        assertTrue(HistoricalBacktester.qualifiesBaselinePrediction("DOWN", 96))
        assertFalse(HistoricalBacktester.qualifiesBaselinePrediction("UP", 81))
        assertFalse(HistoricalBacktester.qualifiesBaselinePrediction("SCAN", 99))
    }

    private fun series(size: Int): List<VisualCandle> =
        (0 until size).map { index ->
            val close = 80.0 + index * 0.16 + sin(index * 0.7) * 0.25
            val open = if (index == 0) close - 0.05 else 80.0 + (index - 1) * 0.16 + sin((index - 1) * 0.7) * 0.25
            VisualCandle(index, open, max(open, close) + 0.08, min(open, close) - 0.08, close, close >= open)
        }
}
