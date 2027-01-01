package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Test

class PayoutBreakEvenTest {
    @Test
    fun breakEvenPercentRoundsUpRatherThanUnderstatingTheRequiredWinRate() {
        assertEquals(56, PayoutAwareSignalGate.breakEvenPercent(0.80))
        assertEquals(54, PayoutAwareSignalGate.breakEvenPercent(0.86))
        assertEquals(50, PayoutAwareSignalGate.breakEvenPercent(1.0))
        assertEquals(100, PayoutAwareSignalGate.breakEvenPercent(0.0))
    }
}
