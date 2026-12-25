package com.diyar.lens;

import org.junit.Test;
import static org.junit.Assert.*;

public class CycleClockTest {
    @Test public void nextBoundaryUsesConfiguredOffset() {
        assertEquals(20000L,CycleClock.nextBoundary(15000L,10,0));
        assertEquals(20000L,CycleClock.nextBoundary(9900L,10,200));
    }
    @Test public void remainingTimeNeverIncludesTheOffsetTwice() {
        assertEquals(9900L,CycleClock.remainingMillis(9900L,10,200));
        assertEquals(100L,CycleClock.remainingMillis(19900L,10,0));
    }
    @Test public void cycleLengthIsClampedToSupportedRange() {
        assertEquals(5000L,CycleClock.cycleMillis(1));
        assertEquals(300000L,CycleClock.cycleMillis(500));
    }
    @Test public void preAlertFiresOnlyInsideFiveSecondLeadWindow() {
        assertFalse(CycleClock.isPreAlertDue(14999L,20000L,5000L));
        assertTrue(CycleClock.isPreAlertDue(15000L,20000L,5000L));
        assertTrue(CycleClock.isPreAlertDue(19999L,20000L,5000L));
        assertFalse(CycleClock.isPreAlertDue(20000L,20000L,5000L));
        assertFalse(CycleClock.isPreAlertDue(19000L,20000L,0L));
    }

    @Test public void manualSyncFindsNearestBoundary() {
        assertEquals(-350,CycleClock.offsetForObservedBoundary(10350L,10));
        assertEquals(200,CycleClock.offsetForObservedBoundary(19800L,10));
    }
}
