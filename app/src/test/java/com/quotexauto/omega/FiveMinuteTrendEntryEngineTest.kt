package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FiveMinuteTrendEntryEngineTest {
    @Test
    fun aggregatesOnlyCompleteConsecutiveFiveMinuteBuckets() {
        val complete = (0 until 10).map { index ->
            val price = 100.0 + index * 0.1
            ScreenM1Candle(index * 60_000L, price, price + 0.2, price - 0.1, price + 0.1)
        }
        val withGap = complete.filterNot { it.timestampMillis == 2L * 60_000L }

        assertEquals(2, FiveMinuteTrendEntryEngine.aggregateFiveMinute(complete).size)
        assertEquals(1, FiveMinuteTrendEntryEngine.aggregateFiveMinute(withGap).size)
    }

    @Test
    fun requiresFullM5Ema50WarmupBeforeAnyDirectionalSignal() {
        val history = risingHistory(249)
        val result = FiveMinuteTrendEntryEngine.evaluate(
            history,
            null,
            IndicatorEngine.waitDecision("test", history.size)
        )

        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("250"))
    }

    @Test
    fun requiresCurrentM1CandleToConfirmRejectionAfterWarmup() {
        val history = risingHistory(FiveMinuteTrendEntryEngine.MIN_M1_CANDLES)
        val result = FiveMinuteTrendEntryEngine.evaluate(
            history,
            null,
            IndicatorEngine.waitDecision("test", history.size)
        )

        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("شمعة M1 جارية"))
        assertTrue(result.strategyName.contains("EMA20/50"))
    }

    @Test
    fun rejectsMinuteGapsInsteadOfInventingMissingCandles() {
        val history = risingHistory(300).filterNot { it.timestampMillis == 121L * 60_000L }
        val result = FiveMinuteTrendEntryEngine.evaluate(
            history,
            null,
            IndicatorEngine.waitDecision("test", history.size)
        )

        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("متصلة"))
    }

    private fun risingHistory(count: Int): List<ScreenM1Candle> {
        val result = ArrayList<ScreenM1Candle>(count)
        var price = 100.0
        repeat(count) { index ->
            val open = price
            val close = open + 0.05
            result.add(
                ScreenM1Candle(
                    timestampMillis = index * 60_000L,
                    open = open,
                    high = close + 0.10,
                    low = open - 0.10,
                    close = close
                )
            )
            price = close
        }
        return result
    }
}
