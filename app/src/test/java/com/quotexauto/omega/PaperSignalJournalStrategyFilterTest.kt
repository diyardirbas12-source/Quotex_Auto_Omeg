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
    fun rejectsNonSignalAndUnrelatedStrategiesFromOutcomeTracking() {
        assertFalse(PaperSignalJournal.isTrackedStrategy("Adaptive · M1 Router"))
        assertFalse(PaperSignalJournal.isTrackedStrategy("Random diagnostic"))
    }
}
