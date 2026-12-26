package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test
    fun onlyPublishesInsideLastTwoSecondsOfEachMinute() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.shouldPublish(57_999L))
        assertTrue(gate.shouldPublish(58_000L))
        assertFalse(gate.shouldPublish(58_500L))
        assertFalse(gate.shouldPublish(59_999L))
        assertFalse(gate.shouldPublish(60_000L))
        assertFalse(gate.shouldPublish(117_999L))
        assertTrue(gate.shouldPublish(118_000L))
    }

    @Test
    fun oneSignalCanBePublishedAtMostOncePerMinute() {
        val gate = CandleCloseSignalGate()
        assertTrue(gate.shouldPublish(59_000L))
        assertFalse(gate.shouldPublish(59_500L))
        assertFalse(gate.shouldPublish(59_999L))
        assertTrue(gate.shouldPublish(119_000L))
    }

    @Test
    fun resetAllowsNextEligibleWindowToBeUsedAgain() {
        val gate = CandleCloseSignalGate()
        assertTrue(gate.shouldPublish(59_000L))
        gate.reset()
        assertTrue(gate.shouldPublish(59_100L))
    }
}
