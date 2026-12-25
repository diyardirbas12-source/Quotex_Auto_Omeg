package com.diyar.lens;

import org.junit.Test;
import static org.junit.Assert.*;

public class AutoOutcomeVerifierTest {
    @Test public void acceptsOnlyRepeatedStableDirection() {
        AutoOutcomeVerifier verifier=new AutoOutcomeVerifier();
        assertEquals(-1,verifier.observe(1,500,4,0.9,0.8,1000,10));
        assertEquals(-1,verifier.observe(1,501,5,0.9,0.8,1350,10));
        assertEquals(-1,verifier.observe(1,500,6,0.9,0.8,1700,10));
        assertEquals(1,verifier.observe(1,502,7,0.9,0.8,2050,10));
    }

    @Test public void directionChangeRestartsConfirmation() {
        AutoOutcomeVerifier verifier=new AutoOutcomeVerifier();
        verifier.observe(1,500,4,0.9,0.8,1000,10);
        verifier.observe(1,500,4,0.9,0.8,1350,10);
        assertEquals(-1,verifier.observe(-1,500,5,0.9,0.8,1700,10));
        assertEquals(-1,verifier.observe(-1,501,5,0.9,0.8,2050,10));
        assertEquals(-1,verifier.observe(-1,502,5,0.9,0.8,2400,10));
        assertEquals(0,verifier.observe(-1,501,5,0.9,0.8,2750,10));
    }

    @Test public void rejectsUnstableFramesAndLargeCandleJumps() {
        AutoOutcomeVerifier verifier=new AutoOutcomeVerifier();
        assertEquals(-1,verifier.observe(1,500,2,0.9,0.8,1000,10));
        assertEquals(-1,verifier.observe(1,500,4,0.9,0.8,1350,10));
        assertEquals(-1,verifier.observe(1,530,4,0.9,0.8,1700,10));
        assertEquals(-1,verifier.observe(1,531,4,0.9,0.8,2050,10));
    }

    @Test public void rejectsBorderlineTrackingQualityForTrainingLabels() {
        AutoOutcomeVerifier verifier=new AutoOutcomeVerifier();
        assertEquals(-1,verifier.observe(1,500,4,0.70,0.90,1000,10));
        assertEquals(-1,verifier.observe(1,500,4,0.90,0.70,1350,10));
    }

    @Test public void rejectsPoorImageQualityAndLongGaps() {
        AutoOutcomeVerifier verifier=new AutoOutcomeVerifier();
        assertEquals(-1,verifier.observe(1,500,4,0.9,0.5,1000,10));
        assertEquals(-1,verifier.observe(1,500,4,0.9,0.8,1400,10));
        assertEquals(-1,verifier.observe(1,500,4,0.9,0.8,2700,10));
    }
}
