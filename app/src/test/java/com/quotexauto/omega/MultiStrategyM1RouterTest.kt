package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class MultiStrategyM1RouterTest {
    @Test
    fun onlyTwoNamedStrategiesAreActive() {
        assertEquals(2, MultiStrategyM1Router.ACTIVE_STRATEGY_COUNT)
        assertEquals(
            listOf(
                "M1 Trend Pullback Continuation",
                "M1 False Breakout Reversal"
            ),
            MultiStrategyM1Router.ACTIVE_STRATEGY_NAMES
        )
    }

    @Test
    fun requiresFortyClosedM1Candles() {
        val result = MultiStrategyM1Router.evaluate(
            flatBars(39), null, 1_800_000_000_000L + 30_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("40"))
    }

    @Test
    fun refusesToUseAClosedCandleAsTheLiveEntryTrigger() {
        val closed = flatBars(40)
        val result = MultiStrategyM1Router.evaluate(
            closed, null, 1_800_000_000_000L + 30_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("الجارية"))
    }

    @Test
    fun flatMarketDoesNotProduceAnArtificialSignal() {
        val closed = flatBars(40)
        val forming = candle(40, 100.0, 100.08, 99.92, 100.01)
        val result = MultiStrategyM1Router.evaluate(
            closed, forming, 1_800_000_000_000L + 30_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.strategyConsensus.contains("Trend Pullback"))
        assertTrue(result.strategyConsensus.contains("False Breakout"))
    }

    @Test
    fun confirmedFalseBreakoutCanProduceTheSecondSetupInARange() {
        val closed = flatBars(39) + candle(39, 100.05, 100.16, 99.96, 100.04)
        val forming = candle(40, 100.04, 100.05, 99.90, 99.92)
        val result = MultiStrategyM1Router.evaluate(
            closed, forming, 1_800_000_000_000L + 30_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("DOWN", result.signal)
        assertEquals(
            "M1 False Breakout Reversal",
            result.strategyName
        )
        assertTrue(result.strengthScore >= MultiStrategyM1Router.MIN_FINAL_SCORE)
    }

    @Test
    fun mapsVisibleClosedCandlesToUtcM1Boundaries() {
        val now = 1_800_000_000_000L + 37_000L
        val mapped = MultiStrategyM1Router.mapClosedBarsToQuotexMinutes(flatBars(40), now)!!
        val expectedLast = Math.floorDiv(now, 60_000L) * 60_000L - 60_000L
        assertEquals(expectedLast, mapped.last().timestampMillis)
        assertEquals(60_000L, mapped.last().timestampMillis - mapped[mapped.lastIndex - 1].timestampMillis)
        assertTrue(mapped.all { it.timestampMillis % 60_000L == 0L })
    }

    @Test
    fun refusesIrregularCandleSpacingInsteadOfInventingMissingMinutes() {
        val missing = flatBars(40).filterNot { it.x == 20 }
        assertFalse(MultiStrategyM1Router.hasConsistentHorizontalCadence(missing))
        assertNull(
            MultiStrategyM1Router.mapClosedBarsToQuotexMinutes(
                missing, 1_800_000_000_000L + 30_000L
            )
        )
    }

    @Test
    fun rejectsInvalidOrOutOfOrderFormingCandle() {
        val closed = flatBars(40)
        val invalid = VisualCandle(40, 100.0, 99.0, 101.0, 100.5, true)
        val result = MultiStrategyM1Router.evaluate(
            closed, invalid, 1_800_000_000_000L + 30_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("غير صالحة") || result.reason.contains("غير متصلة"))
    }

    private fun flatBars(size: Int): List<VisualCandle> =
        (0 until size).map { index ->
            candle(index, 100.0, 100.10, 99.90, 100.02)
        }

    private fun candle(index: Int, open: Double, high: Double, low: Double, close: Double) =
        VisualCandle(
            x = index,
            open = open,
            high = max(high, max(open, close)),
            low = min(low, min(open, close)),
            close = close,
            bullish = close >= open
        )
}
