package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class StrategyEngineTest {
    @Test
    fun dualStrategyEngineKeepsLegacyNameForJournalCompatibility() {
        assertTrue(StrategyEngine.SIMPLE_MOMENTUM.contains("Dual Strategy"))
        assertEquals(
            "M1 Multi-Horizon Confirmation · EMA 9/21/34/50 + DMI + RSI + MACD + Price Action",
            StrategyEngine.LEGACY_SIMPLE_MOMENTUM
        )
    }

    @Test
    fun validChartReportsIndependentSecondStrategyVote() {
        val closes = bullishSeries(60)
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertTrue(result.signal == "UP" || result.signal == "DOWN")
        assertTrue(result.reason.contains("الاستراتيجية الثانية"))
    }

    @Test
    fun requiresTwoValidClosedCandlesAtMinimum() {
        val closes = listOf(100.0)
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("2"))
    }

    @Test
    fun twoValidClosedCandlesProduceAPreliminaryDirection() {
        val closes = listOf(100.0, 100.8)
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("UP", result.signal)
        assertTrue(result.strengthScore in 25..96)
    }

    @Test
    fun clearBullishTrendSignalsWithTwentyFourCandles() {
        val closes = bullishSeries(24)
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("UP", result.signal)
        assertTrue(result.strengthScore >= StrategyEngine.ENTRY_SCORE_FLOOR)
        assertTrue(result.reason.contains("ADX="))
        assertTrue(result.reason.contains("اتفاق المجموعات"))
    }

    @Test
    fun clearBearishTrendSignalsWithTwentyFourCandles() {
        val closes = bullishSeries(24).map { 250.0 - it }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("DOWN", result.signal)
        assertTrue(result.strengthScore >= StrategyEngine.ENTRY_SCORE_FLOOR)
    }

    @Test
    fun longerBullishTrendStillSignals() {
        val closes = bullishSeries(60)
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("UP", result.signal)
        assertTrue(result.strengthScore >= 82)
    }

    @Test
    fun longerBearishTrendStillSignals() {
        val closes = bullishSeries(60).map { 250.0 - it }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("DOWN", result.signal)
        assertTrue(result.strengthScore >= 82)
    }

    @Test
    fun oneOppositeColorCandleDoesNotAutomaticallyCancelTheTrend() {
        val closes = bullishSeries(60)
        val bars = candles(closes).toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = last.copy(
            open = last.close + 0.25,
            high = last.close + 0.30,
            low = last.close - 0.12,
            bullish = false
        )

        val result = StrategyEngine.evaluate(closes, bars)

        assertEquals("UP", result.signal)
    }

    @Test
    fun validSidewaysCompressionStillReturnsTheStrongestDirection() {
        val closes = (0 until 60).map { 100.0 + sin(it * 0.9) * 0.08 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertTrue(result.signal == "UP" || result.signal == "DOWN")
        assertTrue(result.reason.contains("التوافق الفني"))
    }

    @Test
    fun noisyMixedMarketReturnsDirectionWithConfluenceScore() {
        val closes = (0 until 60).map { 100.0 + it * 0.015 + sin(it * 0.8) * 0.55 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertTrue(result.signal == "UP" || result.signal == "DOWN")
        assertTrue(result.strengthScore in StrategyEngine.ENTRY_SCORE_FLOOR..96)
    }

    @Test
    fun exhaustedMomentumRemainsDirectionalButReceivesRiskPenalty() {
        val closes = (0 until 60).map { 100.0 + it * 0.18 + sin(it * 0.4) * 0.12 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertEquals("UP", result.signal)
        assertTrue(result.reason.contains("RSI متطرف") || result.reason.contains("ممتد"))
    }

    @Test
    fun shortHistoryStillReturnsDirectionButReceivesLowerConfirmationScore() {
        val short = StrategyEngine.evaluate(bullishSeries(10), candles(bullishSeries(10)))
        val mature = StrategyEngine.evaluate(bullishSeries(60), candles(bullishSeries(60)))

        assertEquals("UP", short.signal)
        assertEquals("UP", mature.signal)
        assertTrue(short.strengthScore < mature.strengthScore)
        assertTrue(short.reason.contains("العينة قصيرة جدًا"))
    }

    @Test
    fun mismatchedScreenCloseInvalidatesTheWholeDecision() {
        val closes = bullishSeries(60)
        val bars = candles(closes).toMutableList()
        bars[bars.lastIndex] = bars.last().copy(close = bars.last().close + 1.0)

        val result = StrategyEngine.evaluate(closes, bars)

        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("غير متسقة"))
    }

    @Test
    fun nonIncreasingCandlePositionsInvalidateTheWholeDecision() {
        val closes = bullishSeries(60)
        val bars = candles(closes).toMutableList()
        bars[30] = bars[30].copy(x = bars[29].x)

        val result = StrategyEngine.evaluate(closes, bars)

        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("غير متسقة"))
    }

    @Test
    fun everyValidChartProducesOneOfTheTwoDirections() {
        val closes = (0..120).map { 100.0 + it * 0.12 + sin(it * 0.7) * 0.8 }
        val result = StrategyEngine.evaluate(closes, candles(closes))

        assertTrue(result.signal == "UP" || result.signal == "DOWN")
    }

    private fun bullishSeries(size: Int): List<Double> =
        (0 until size).map { 100.0 + it * 0.15 + sin(it * 1.1) * 0.7 }

    private fun candles(closes: List<Double>): List<VisualCandle> =
        closes.mapIndexed { index, close ->
            val open = if (index == 0) close - 0.1 else closes[index - 1]
            VisualCandle(
                x = index,
                open = open,
                high = max(open, close) + 0.10,
                low = min(open, close) - 0.12,
                close = close,
                bullish = close > open
            )
        }
}
