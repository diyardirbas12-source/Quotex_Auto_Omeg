package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperSignalJournalStrategyFilterTest {
    @Test
    fun includesTheLiveMultiStrategyRouterInOutcomeTracking() {
        assertTrue(PaperSignalJournal.isTrackedStrategy(M1AlligatorStrategy.STRATEGY_NAME))
        assertTrue(PaperSignalJournal.isTrackedStrategy(DonchianContinuation.NAME))
        assertTrue(PaperSignalJournal.isTrackedStrategy("Adaptive · M1 Router · Ichimoku Cloud"))
    }

    @Test
    fun newlyIntegratedRouterStrategiesAreIncludedInOutcomeTracking() {
        assertTrue(PaperSignalJournal.isTrackedStrategy("Adaptive · M1 Router · M1 Trend Continuation"))
        assertTrue(PaperSignalJournal.isTrackedStrategy("Adaptive · M1 Router · Candle Sequence Analysis"))
        assertTrue(PaperSignalJournal.isTrackedStrategy("Adaptive · M1 Router · False Breakout Filter"))
        assertTrue(PaperSignalJournal.isTrackedStrategy("Adaptive · M1 Router · Change of Character (CHoCH)"))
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
                formingTrackId = 51L
            )
        )
        assertEquals(
            52L,
            PaperOutcomeEvaluator.targetTrackForInterval(
                expectedIntervalId = targetInterval,
                observedIntervalId = targetInterval,
                formingTrackId = 52L
            )
        )
        assertEquals(
            null,
            PaperOutcomeEvaluator.targetTrackForInterval(
                expectedIntervalId = targetInterval,
                observedIntervalId = targetInterval + 1L,
                formingTrackId = 53L
            )
        )
        assertEquals(
            null,
            PaperOutcomeEvaluator.targetTrackForInterval(
                expectedIntervalId = targetInterval,
                observedIntervalId = targetInterval,
                formingTrackId = 0L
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
    fun rejectsNonSignalAndUnrelatedStrategiesFromOutcomeTracking() {
        assertFalse(PaperSignalJournal.isTrackedStrategy("Adaptive · M1 Router"))
        assertFalse(PaperSignalJournal.isTrackedStrategy("Random diagnostic"))
    }
}
