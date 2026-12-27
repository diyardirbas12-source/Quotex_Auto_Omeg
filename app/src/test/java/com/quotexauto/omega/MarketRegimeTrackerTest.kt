package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketRegimeTrackerTest {
    @Test
    fun reportsOnlyActualRegimeTransitions() {
        val tracker = MarketRegimeTracker()
        assertFalse(tracker.observe("اتجاه صاعد").changed)
        assertFalse(tracker.observe("اتجاه صاعد").changed)
        val change = tracker.observe("عرضي")
        assertTrue(change.changed)
        assertEquals("اتجاه صاعد", change.previous)
        assertEquals(1, change.changeCount)
        assertTrue(change.displayLabel.contains("تغير"))
    }

    @Test
    fun resetStartsANewIndependentSession() {
        val tracker = MarketRegimeTracker()
        tracker.observe("اتجاه صاعد")
        tracker.observe("عرضي")
        tracker.reset()
        val first = tracker.observe("عرضي")
        assertFalse(first.changed)
        assertEquals(0, first.changeCount)
    }
}
