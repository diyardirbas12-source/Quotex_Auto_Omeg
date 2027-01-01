package com.quotexauto.omega

import org.junit.Assert.*
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test fun opensTwelveSecondsBeforeAndLocksBetweenSixAndFourPointFiveSecondsBeforeEntry() {
        val gate=CandleCloseSignalGate()
        assertFalse(gate.isInPublishWindow(47_999L))
        assertTrue(gate.isInPublishWindow(48_000L))
        assertTrue(gate.isInPublishWindow(55_500L))
        assertFalse(gate.isInPublishWindow(55_501L))
        assertFalse(gate.isFinalizationTime(53_999L))
        assertTrue(gate.isFinalizationTime(54_000L))
        assertTrue(gate.isFinalizationTime(54_500L))
        assertTrue(gate.isFinalizationTime(55_500L))
        assertFalse(gate.isFinalizationTime(55_501L))
    }
    @Test fun skipsMinuteOnlyAfterTheFourPointFiveSecondDeadline() {
        val gate=CandleCloseSignalGate()
        assertFalse(gate.isDeadlineMissed(54_000L))
        assertFalse(gate.isDeadlineMissed(55_500L))
        assertTrue(gate.isDeadlineMissed(55_501L))
        assertTrue(gate.isDeadlineMissed(59_000L))
        assertFalse(gate.isDeadlineMissed(60_000L))
    }
    @Test fun startsANewWindowForTheNextMinute() {
        val gate=CandleCloseSignalGate()
        assertEquals(0L,gate.intervalId(59_999L))
        assertEquals(1L,gate.intervalId(60_000L))
        assertTrue(gate.isInPublishWindow(108_000L))
        assertTrue(gate.isFinalizationTime(114_000L))
        assertTrue(gate.isFinalizationTime(114_500L))
        assertTrue(gate.isFinalizationTime(115_500L))
    }
    @Test fun confirmsOnlyAfterTwoDistinctFreshSameDirectionFrames() {
        val gate=PreCloseSignalStabilityGate()
        assertFalse(gate.observe("EURUSD|M1|AUTO|Alligator","UP",100L,10L,1_000L))
        assertFalse(gate.observe("EURUSD|M1|AUTO|Alligator","UP",100L,10L,1_300L))
        assertTrue(gate.observe("EURUSD|M1|AUTO|Alligator","UP",100L,11L,1_350L))
        assertTrue(gate.observe("EURUSD|M1|AUTO|Alligator","UP",100L,12L,1_650L))
    }
    @Test fun pairOrStrategyChangeCannotReusePreviousFrameConfirmation() {
        val gate=PreCloseSignalStabilityGate()
        assertFalse(gate.observe("EURUSD|M1|AUTO|Alligator","UP",100L,1L,1_000L))
        assertTrue(gate.observe("EURUSD|M1|AUTO|Alligator","UP",100L,2L,1_300L))
        assertFalse(gate.observe("GBPUSD|M1|AUTO|Alligator","UP",100L,3L,1_600L))
        assertFalse(gate.observe("GBPUSD|M1|AUTO|Supertrend","UP",100L,4L,1_900L))
        assertTrue(gate.observe("GBPUSD|M1|AUTO|Supertrend","UP",100L,5L,2_200L))
    }

    @Test fun directionFlipAndStaleGapRestartConfirmation() {
        val gate=PreCloseSignalStabilityGate()
        assertFalse(gate.observe("EURUSD|M1|AUTO|Alligator","UP",100L,1L,1_000L))
        assertFalse(gate.observe("EURUSD|M1|AUTO|Alligator","DOWN",100L,2L,1_300L))
        assertTrue(gate.observe("EURUSD|M1|AUTO|Alligator","DOWN",100L,3L,1_600L))
        assertFalse(gate.observe("EURUSD|M1|AUTO|Alligator","DOWN",100L,4L,3_000L))
    }
    @Test fun eachNewTargetMinuteNeedsFreshConfirmation() {
        val gate=PreCloseSignalStabilityGate()
        assertFalse(gate.observe("EURUSD|M1|AUTO|Alligator","UP",100L,1L,1_000L))
        assertTrue(gate.observe("EURUSD|M1|AUTO|Alligator","UP",100L,2L,1_300L))
        assertFalse(gate.observe("EURUSD|M1|AUTO|Alligator","UP",101L,3L,1_600L))
    }
}
