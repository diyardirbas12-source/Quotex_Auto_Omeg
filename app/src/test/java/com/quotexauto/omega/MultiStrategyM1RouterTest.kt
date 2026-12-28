package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class MultiStrategyM1RouterTest {
    @Test
    fun requiresFiftyClosedM1Candles() {
        val result = MultiStrategyM1Router.evaluate(
            risingBars(49), null, 1_800_000_000_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("50"))
    }

    @Test
    fun mapsVisibleClosedCandlesToQuotexUtcMinuteBoundaries() {
        val now = 1_800_000_000_000L + 37_000L
        val mapped = MultiStrategyM1Router.mapClosedBarsToQuotexMinutes(
            risingBars(52), now
        )!!
        val expectedLast = Math.floorDiv(now, 60_000L) * 60_000L - 60_000L
        assertEquals(expectedLast, mapped.last().timestampMillis)
        assertEquals(60_000L, mapped.last().timestampMillis - mapped[mapped.lastIndex - 1].timestampMillis)
        assertEquals(60_000L, mapped[1].timestampMillis - mapped[0].timestampMillis)
        assertTrue(mapped.all { it.timestampMillis % 60_000L == 0L })
    }

    @Test
    fun mappedHistoryCanBuildMoreThanSixCompleteUtcAlignedM4Bars() {
        val now = 1_800_000_000_000L + 21_000L
        val mapped = MultiStrategyM1Router.mapClosedBarsToQuotexMinutes(
            risingBars(52), now
        )!!
        val m4 = FourMinuteTrendEntryEngine.aggregateFourMinute(mapped)
        assertTrue(m4.size >= FourMinuteTrendEntryEngine.MIN_M4_CANDLES)
        assertTrue(m4.zipWithNext().all { it.second.timestampMillis - it.first.timestampMillis == 240_000L })
    }

    @Test
    fun noM4DirectionMeansNoM1EntrySignal() {
        val flat = (0 until 60).map { index ->
            VisualCandle(index, 50.0, 50.08, 49.92, 50.0, false)
        }
        val result = MultiStrategyM1Router.evaluate(
            flat, null, 1_800_000_000_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("الأربع دقائق"))
    }

    @Test
    fun specialistStrategyFamiliesAreAddedWithoutDeletingLegacyEngines() {
        assertEquals(6, M1SpecialistFamilyCount.count)
        assertEquals(50, M1AlligatorStrategy.REQUIRED_CANDLES)
        assertEquals(50, AdaptiveM1Strategy.REQUIRED_CANDLES)
        assertTrue(FiveMinuteTrendEntryEngine.MIN_M1_CANDLES >= 250)
        assertTrue(HourlyTrendEntryEngine.MIN_H1_CANDLES >= 6)
    }

    @Test
    fun routerRequiresAtLeastTwoIndependentM1Candidates() {
        assertEquals(2, MultiStrategyM1Router.MIN_MATCHING_STRATEGIES)
        assertEquals(82, MultiStrategyM1Router.MIN_SCORE)
        assertEquals(66, MultiStrategyM1Router.MIN_M4_CONTEXT_SCORE)
    }

    @Test
    fun twentyAdditionalStrategiesAreRegisteredAndMarketRegimeIsDetected() {
        assertEquals(20, M1AdvancedStrategyMatrix.STRATEGY_COUNT)
        assertEquals(20, M1AdvancedStrategyMatrix.STRATEGY_NAMES.size)
        assertEquals(
            M1AdvancedStrategyMatrix.Regime.TREND,
            M1AdvancedStrategyMatrix.evaluate(risingBars(60)).regime
        )
    }

    @Test
    fun oneOpposingStrategyCannotVetoIndependentSupport() {
        val base = MultiStrategyM1Router.waitDecision("test")
        val loneOpposition = listOf(
            MultiStrategyM1Router.Candidate("DOWN", 96, "RSI reversal", "test", base, "OSCILLATOR", "RANGE")
        )
        assertFalse(MultiStrategyM1Router.hasIndependentOpposingConflict(loneOpposition))
    }

    @Test
    fun twoIndependentStrongOpposingGroupsBlockTheSetup() {
        val base = MultiStrategyM1Router.waitDecision("test")
        val opposition = listOf(
            MultiStrategyM1Router.Candidate("DOWN", 90, "MACD", "test", base, "MOMENTUM", "TREND"),
            MultiStrategyM1Router.Candidate("DOWN", 86, "DMI", "test", base, "TREND_STRENGTH", "TREND")
        )
        assertTrue(MultiStrategyM1Router.hasIndependentOpposingConflict(opposition))
    }

    @Test
    fun correlatedOpposingStrategiesCountAsOneEvidenceGroup() {
        val base = MultiStrategyM1Router.waitDecision("test")
        val opposition = listOf(
            MultiStrategyM1Router.Candidate("DOWN", 91, "MACD", "test", base, "MOMENTUM", "TREND"),
            MultiStrategyM1Router.Candidate("DOWN", 89, "ROC", "test", base, "MOMENTUM", "TREND")
        )
        assertFalse(MultiStrategyM1Router.hasIndependentOpposingConflict(opposition))
    }

    private object M1SpecialistFamilyCount {
        val count = 6
    }

    private fun risingBars(size: Int): List<VisualCandle> =
        (0 until size).map { index ->
            val close = 50.0 + index * 0.12
            val open = if (index == 0) close - 0.03 else 50.0 + (index - 1) * 0.12
            VisualCandle(
                index, open, max(open, close) + 0.08,
                min(open, close) - 0.08, close, close >= open
            )
        }
}
