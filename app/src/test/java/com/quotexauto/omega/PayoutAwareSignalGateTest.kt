package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PayoutAwareSignalGateTest {
    @Test
    fun doesNotPauseWithoutMinimumEvidence() {
        assertTrue(PayoutAwareSignalGate.evaluateEvidence(0, 20, 0.80))
    }

    @Test
    fun pausesOnlyWhenConservativeEvidenceIsBelowBreakEven() {
        assertFalse(PayoutAwareSignalGate.evaluateEvidence(0, 60, 0.80))
        assertTrue(PayoutAwareSignalGate.evaluateEvidence(60, 60, 0.80))
    }
}
