package com.quotexauto.omega

import org.junit.Assert.assertFalse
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
    fun rejectsNonSignalAndUnrelatedStrategiesFromOutcomeTracking() {
        assertFalse(PaperSignalJournal.isTrackedStrategy("Adaptive · M1 Router"))
        assertFalse(PaperSignalJournal.isTrackedStrategy("Random diagnostic"))
    }
}
