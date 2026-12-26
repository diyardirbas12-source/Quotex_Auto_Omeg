package com.diyar.lens;

import org.junit.Test;
import static org.junit.Assert.*;

public class PreSignalGateTest {
    @Test public void acceptsOnlyFreshStableClearLiveChartFrames() {
        assertNull(PreSignalGate.frameFailure(true,1500,4,0.82,0.75,8));
    }

    @Test public void rejectsOldOrMissingFrames() {
        assertEquals("NO_CANDLES",PreSignalGate.frameFailure(false,100,5,0.9,0.9,8));
        assertEquals("TOO_FEW_CANDLES",PreSignalGate.frameFailure(true,100,5,0.9,0.9,5));
        assertEquals("NO_CANDLES",PreSignalGate.frameFailure(true,100,5,0.9,0.9,3));
        assertEquals("STALE_FRAME",PreSignalGate.frameFailure(true,2001,5,0.9,0.9,8));
    }

    @Test public void rejectsUnstableOrLowQualityFrames() {
        assertEquals("UNSTABLE_TRACK",PreSignalGate.frameFailure(true,500,2,0.9,0.9,8));
        assertEquals("UNSTABLE_TRACK",PreSignalGate.frameFailure(true,500,4,0.74,0.9,8));
        assertEquals("LOW_QUALITY",PreSignalGate.frameFailure(true,500,4,0.8,0.64,8));
    }

    @Test public void neverPromotesAnUnqualifiedModel() {
        assertEquals("WAIT",PreSignalGate.decide(false,"UP").label);
        assertEquals("WAIT",PreSignalGate.decide(true,"WAIT").label);
        assertEquals("UP",PreSignalGate.decide(true,"UP").label);
        assertEquals("DOWN",PreSignalGate.decide(true,"DOWN").label);
    }
}
