package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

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
    fun oneStrategyUsesM5ForDirectionAndM1ForEntryTiming() {
        val closes = mutableListOf(100.0)
        for (index in 1..50) {
            closes.add(closes.last() + if (index % 2 == 1) 0.28 else -0.14)
        }
        closes[47] = closes[46] - 0.14
        closes[48] = closes[47] - 0.14
        closes[49] = closes[48] + 0.12
        closes[50] = closes[49] + 0.14

        val history = (0 until 50).map { index ->
            val open = closes[index]
            val close = closes[index + 1]
            ScreenM1Candle(
                timestampMillis = index * 60_000L,
                open = open,
                high = max(open, close) + 0.12,
                low = min(open, close) - 0.12,
                close = close
            )
        }
        val last = history.last()
        val forming = VisualCandle(
            x = 60,
            open = last.close,
            high = last.close + 0.34,
            low = last.close - 0.08,
            close = last.close + 0.27,
            bullish = true
        )
        val result = FiveMinuteTrendEntryEngine.evaluate(
            history,
            forming,
            IndicatorEngine.waitDecision("test", history.size)
        )

        assertEquals("UP", result.signal)
        assertEquals("M5 Trend + M1 Pullback Continuation", result.strategyName)
        assertTrue(result.strengthScore >= FiveMinuteTrendEntryEngine.MIN_ENTRY_SCORE)
        assertTrue(result.reason.contains("M5"))
    }

    @Test
    fun rejectsHistoryWithMinuteGapInsteadOfInventingFiveMinuteBars() {
        val history = (0 until 45).filterNot { it == 21 }.map { index ->
            val close = 100.0 + index * 0.1
            ScreenM1Candle(index * 60_000L, close - 0.05, close + 0.1, close - 0.1, close)
        }
        val result = FiveMinuteTrendEntryEngine.evaluate(
            history,
            null,
            IndicatorEngine.waitDecision("test", history.size)
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("متصلة"))
    }
}
