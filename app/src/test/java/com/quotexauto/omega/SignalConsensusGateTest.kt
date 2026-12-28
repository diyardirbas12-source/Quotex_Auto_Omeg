package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun fiveFrameGateRequiresThreeStrongMatchingReads() {
        val gate = SignalConsensusGate(windowSize = 5, requiredMatches = 3, minimumScore = 55)
        assertNull(gate.observe(decision("UP", 72)))
        assertNull(gate.observe(decision("UP", 75)))
        assertNotNull(gate.observe(decision("UP", 77)))
    }

    @Test
    fun deadlineFallbackChoosesTheMajorityAndPenalizesSparseEvidence() {
        val gate = SignalConsensusGate(windowSize = 5, requiredMatches = 3, minimumScore = 55)
        gate.observe(decision("UP", 80))
        gate.observe(decision("DOWN", 78))
        gate.observe(decision("UP", 76))
        val fallback = gate.bestAvailable()

        assertNotNull(fallback)
        assertEquals("UP", fallback?.signal)
        assertTrue(fallback!!.strengthScore < 80)
        assertTrue(fallback.reason.contains("أغلبية UP"))
    }

    @Test
    fun deadlineFallbackRejectsAnEvenlySplitAmbiguousWindow() {
        val gate = SignalConsensusGate(windowSize = 5, requiredMatches = 3, minimumScore = 55)
        gate.observe(decision("UP", 80))
        gate.observe(decision("DOWN", 80))
        assertNull(gate.bestAvailable())
    }

    @Test
    fun sevenFrameGateRequiresFourStrongMatchingReads() {
        val gate = SignalConsensusGate(windowSize = 7, requiredMatches = 4, minimumScore = 60)
        assertNull(gate.observe(decision("UP", 72)))
        assertNull(gate.observe(decision("UP", 75)))
        assertNull(gate.observe(decision("UP", 77)))
        assertNotNull(gate.observe(decision("UP", 79)))
    }

    @Test
    fun deadlineFallbackRequiresThreeMatchingReadsInLiveConfiguration() {
        val gate = SignalConsensusGate(windowSize = 7, requiredMatches = 4, minimumScore = 60)
        gate.observe(decision("UP", 80))
        gate.observe(decision("UP", 78))
        assertNull(gate.bestAvailable(minimumMatches = 3))
        gate.observe(decision("UP", 77))
        val fallback = gate.bestAvailable(minimumMatches = 3)
        assertNotNull(fallback)
        assertEquals("UP", fallback?.signal)
        assertTrue(fallback!!.reason.contains("أغلبية UP"))
    }

    @Test
    fun liveSelectiveConfigurationRequiresFiveOfSevenReadsAtScore86() {
        val gate = SignalConsensusGate(windowSize = 7, requiredMatches = 5, minimumScore = 86)
        repeat(4) { index ->
            assertNull(gate.observe(decision("UP", 90)))
        }
        val confirmed = gate.observe(decision("UP", 90))
        assertNotNull(confirmed)
        assertEquals("UP", confirmed?.signal)
    }

    @Test
    fun liveSelectiveConfigurationRejectsFourOfSevenAndSubThresholdScores() {
        val gate = SignalConsensusGate(windowSize = 7, requiredMatches = 5, minimumScore = 86)
        repeat(4) { gate.observe(decision("UP", 90)) }
        repeat(3) { gate.observe(decision("SCAN", 0)) }
        assertNull(gate.bestAvailable(minimumMatches = 5))
        gate.reset()
        repeat(7) { gate.observe(decision("UP", 85)) }
        assertNull(gate.bestAvailable(minimumMatches = 5))
    }


    @Test
    fun requiresStableStrategyIdentityAsWellAsStableDirection() {
        val gate = SignalConsensusGate(windowSize = 5, requiredMatches = 3, minimumScore = 82)
        fun vote(name: String) = decision("UP", 90).copy(strategyName = name)

        assertNull(gate.observe(vote("Alligator")))
        assertNull(gate.observe(vote("Donchian")))
        assertNull(gate.observe(vote("Alligator")))
        val confirmed = gate.observe(vote("Alligator"))
        assertNotNull(confirmed)
        assertEquals("Alligator", confirmed?.strategyName)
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
