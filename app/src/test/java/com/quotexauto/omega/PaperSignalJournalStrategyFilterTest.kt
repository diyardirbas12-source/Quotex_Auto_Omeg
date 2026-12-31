package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperSignalJournalStrategyFilterTest {
    @Test
    fun threeTrioEnginesAreTrackedUnderTheirOwnNames() {
        assertTrue(PaperSignalJournal.isTrackedStrategy(TrioStrategyEngine.ALLIGATOR.title))
        assertTrue(PaperSignalJournal.isTrackedStrategy(MacdHistogramIndependentStrategy.NAME))
        assertTrue(PaperSignalJournal.isTrackedStrategy(SupertrendIndependentStrategy.NAME))
        assertTrue(PaperSignalJournal.isTrackedStrategy(M1AlligatorStrategy.STRATEGY_NAME))
    }

    @Test
    fun allAtlasEnginesAreTrackedAndUnrelatedLegacyLabelsAreNot() {
        assertTrue(PaperSignalJournal.isTrackedStrategy(MovingAverageOnlyStrategy.NAME))
        assertTrue(PaperSignalJournal.isTrackedStrategy(BollingerBandsOnlyStrategy.NAME))
        IndependentStrategyCatalogue.names().forEach { name ->
            assertTrue("Missing independent strategy in paper journal: $name",
                PaperSignalJournal.isTrackedStrategy(name))
        }
        assertFalse(PaperSignalJournal.isTrackedStrategy("M1 Trend Pullback Continuation"))
        assertFalse(PaperSignalJournal.isTrackedStrategy("M1 False Breakout Reversal"))
        assertFalse(PaperSignalJournal.isTrackedStrategy("Donchian Channel Breakout"))
        assertFalse(PaperSignalJournal.isTrackedStrategy("Adaptive · M1 Router · Ichimoku Cloud"))
        assertFalse(PaperSignalJournal.isTrackedStrategy("Change of Character (CHoCH)"))
    }

    @Test
    fun candleSignatureUsesStableTrackIdsInsteadOfRoundedPricesWhenAvailable() {
        val closes = listOf(10.0, 10.1, 10.2, 10.3)
        val first = (0 until 4).map { index ->
            VisualCandle(index, 10.0, 10.5, 9.5, closes[index], true, trackId = index + 100L)
        }
        val scaled = first.map { it.copy(
            open = it.open + 1.234,
            high = it.high + 1.234,
            low = it.low + 1.234,
            close = it.close + 1.234
        ) }
        assertEquals(
            PaperSignalJournal.candleKey(closes, first),
            PaperSignalJournal.candleKey(closes.map { it + 1.234 }, scaled)
        )
        val advanced = first.drop(1) + first.last().copy(trackId = 999L)
        assertNotEquals(
            PaperSignalJournal.candleKey(closes, first),
            PaperSignalJournal.candleKey(closes, advanced)
        )
    }

    @Test
    fun fallbackCandleSignatureRetainsMovementsSmallerThanOneHundredth() {
        val a = PaperSignalJournal.candleKey(listOf(10.001, 10.002, 10.003, 10.004))
        val b = PaperSignalJournal.candleKey(listOf(10.001, 10.002, 10.003, 10.005))
        assertNotEquals(a, b)
    }

    @Test
    fun bindsTargetCandleIdentityOnlyInsideItsOwnMinute() {
        val targetInterval = 30_000_000L
        assertEquals(
            null,
            PaperOutcomeEvaluator.targetTrackForInterval(
                expectedIntervalId = targetInterval,
                observedIntervalId = targetInterval - 1L,
                sourceTrackId = 50L,
                formingTrackId = 51L
            )
        )
        assertEquals(
            52L,
            PaperOutcomeEvaluator.targetTrackForInterval(
                expectedIntervalId = targetInterval,
                observedIntervalId = targetInterval,
                sourceTrackId = 50L,
                formingTrackId = 52L
            )
        )
        assertEquals(
            null,
            PaperOutcomeEvaluator.targetTrackForInterval(
                expectedIntervalId = targetInterval,
                observedIntervalId = targetInterval + 1L,
                sourceTrackId = 50L,
                formingTrackId = 53L
            )
        )
        assertEquals(
            null,
            PaperOutcomeEvaluator.targetTrackForInterval(
                expectedIntervalId = targetInterval,
                observedIntervalId = targetInterval,
                sourceTrackId = 50L,
                formingTrackId = 0L
            )
        )
    }

    @Test
    fun doesNotBindTheOldFormingCandleWhenChartHasNotAdvancedAtMinuteBoundary() {
        assertEquals(
            null,
            PaperOutcomeEvaluator.targetTrackForInterval(
                expectedIntervalId = 30_000_000L,
                observedIntervalId = 30_000_000L,
                sourceTrackId = 52L,
                formingTrackId = 52L
            )
        )
    }

    @Test
    fun resolvesOnlyWhenTheExactTargetTrackBecomesClosed() {
        assertTrue(PaperOutcomeEvaluator.isTargetCandleObserved(52L, 52L))
        assertFalse(PaperOutcomeEvaluator.isTargetCandleObserved(52L, 51L))
        assertFalse(PaperOutcomeEvaluator.isTargetCandleObserved(52L, 53L))
        assertFalse(PaperOutcomeEvaluator.isTargetCandleObserved(0L, 52L))
    }

    @Test
    fun paperOutcomeUsesTargetCandleOpenAndCloseFromTheSameScale() {
        val bullish = VisualCandle(10, 50.0, 54.0, 49.0, 53.0, true, trackId = 52L)
        val bearish = VisualCandle(10, 53.0, 54.0, 49.0, 50.0, false, trackId = 53L)
        assertEquals("WIN", PaperOutcomeEvaluator.evaluateTargetCandle("UP", bullish))
        assertEquals("LOSS", PaperOutcomeEvaluator.evaluateTargetCandle("DOWN", bullish))
        assertEquals("WIN", PaperOutcomeEvaluator.evaluateTargetCandle("DOWN", bearish))
        assertEquals("LOSS", PaperOutcomeEvaluator.evaluateTargetCandle("UP", bearish))
    }

    @Test
    fun targetCandleDojiAndMalformedOhlcAreNotWinsOrLosses() {
        val doji = VisualCandle(10, 50.0, 54.0, 49.0, 50.1, true, trackId = 52L)
        val invalid = VisualCandle(10, 50.0, 49.0, 51.0, 52.0, true, trackId = 53L)
        assertEquals("DRAW", PaperOutcomeEvaluator.evaluateTargetCandle("UP", doji))
        assertEquals("INVALID", PaperOutcomeEvaluator.evaluateTargetCandle("DOWN", invalid))
        assertEquals("INVALID", PaperOutcomeEvaluator.evaluateTargetCandle("SIDEWAYS", doji))
    }

    @Test
    fun rejectsNonSignalAndUnrelatedStrategiesFromOutcomeTracking() {
        assertFalse(PaperSignalJournal.isTrackedStrategy("Adaptive · M1 Router"))
        assertFalse(PaperSignalJournal.isTrackedStrategy("Random diagnostic"))
    }
}
