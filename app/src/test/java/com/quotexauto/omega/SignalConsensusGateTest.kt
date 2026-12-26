package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SignalConsensusGateTest {
    @Test
    fun confirmsAfterTwoOfThreeMatchingFrames() {
        val gate = SignalConsensusGate()
        val candidate = decision("UP", 54)

        assertNull(gate.observe(candidate))
        assertNotNull(gate.observe(candidate))
    }

    @Test
    fun rejectsSingleFrameSpikeAndMixedDirections() {
        val gate = SignalConsensusGate()
        gate.observe(decision("UP", 90))
        gate.observe(decision("SCAN", 0))
        gate.observe(decision("DOWN", 91))
        gate.observe(decision("SCAN", 0))

        assertNull(gate.observe(decision("SCAN", 0)))
    }

    @Test
    fun acceptsModerateDirectionalScoresInsteadOfSuppressingThem() {
        val gate = SignalConsensusGate()
        assertNull(gate.observe(decision("UP", 42)))
        assertNotNull(gate.observe(decision("UP", 42)))
    }

    @Test
    fun consensusUsesMeanScoreAcrossAgreeingFrames() {
        val gate = SignalConsensusGate()
        gate.observe(decision("DOWN", 81))
        gate.observe(decision("DOWN", 89))
        val confirmed = gate.observe(decision("DOWN", 83))

        assertNotNull(confirmed)
        assertEquals("DOWN", confirmed?.signal)
        assertEquals(84, confirmed?.strengthScore)
        assertEquals(true, confirmed?.reason?.contains("متوسط القوة 84/100"))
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
