package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SignalConsensusGateTest {
    @Test
    fun confirmsOnlyAfterThreeMatchingFrames() {
        val gate = SignalConsensusGate()
        val candidate = decision("UP", 84)

        assertNull(gate.observe(candidate))
        assertNull(gate.observe(candidate))
        assertNotNull(gate.observe(candidate))
    }

    @Test
    fun rejectsSingleFrameSpikeAndMixedDirections() {
        val gate = SignalConsensusGate()
        gate.observe(decision("UP", 90))
        gate.observe(decision("WAIT", 0))
        gate.observe(decision("DOWN", 91))
        gate.observe(decision("WAIT", 0))

        assertNull(gate.observe(decision("WAIT", 0)))
    }

    @Test
    fun rejectsCandidatesBelowTheEntryScoreFloor() {
        val gate = SignalConsensusGate()
        repeat(5) { gate.observe(decision("UP", 73)) }

        assertNull(gate.observe(decision("UP", 73)))
    }

    @Test
    fun consensusKeepsTheDirectionAndBestSupportingReason() {
        val gate = SignalConsensusGate()
        gate.observe(decision("DOWN", 81))
        gate.observe(decision("DOWN", 89))
        val confirmed = gate.observe(decision("DOWN", 83))

        assertNotNull(confirmed)
        assertEquals("DOWN", confirmed?.signal)
        assertEquals(89, confirmed?.strengthScore)
        assertEquals(true, confirmed?.reason?.contains("ثبات زمني"))
    }

    private fun decision(signal: String, score: Int) = IndicatorDecision(
        signal = signal,
        rsi = 60.0,
        emaTrend = "UP",
        macdTrend = "UP",
        reason = "test",
        closedCandles = 30,
        strengthScore = score
    )
}
