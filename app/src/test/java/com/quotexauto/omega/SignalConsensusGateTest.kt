package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalConsensusGateTest {
    @Test
    fun requiresTwoOfThreeMatchingFramesForTheSameEngineAndDirection() {
        val gate = SignalConsensusGate(windowSize = 3, requiredMatches = 2, minimumScore = 58)
        val candidate = decision("UP", 62)

        assertNull(gate.observe(candidate))
        val confirmed = gate.observe(candidate)
        assertNotNull(confirmed)
        assertEquals("UP", confirmed?.signal)
        assertEquals("Test Strategy", confirmed?.strategyName)
    }

    @Test
    fun rejectsTwoMatchingFramesBelowTheProductionScoreFloor() {
        val gate = SignalConsensusGate(windowSize = 3, requiredMatches = 2, minimumScore = 58)
        assertNull(gate.observe(decision("UP", 57)))
        assertNull(gate.observe(decision("UP", 57)))
    }

    @Test
    fun productionLikeGateRejectsSingleStrongSpikeAndAcceptsTwoModerateMatchingReads() {
        val gate = SignalConsensusGate(windowSize = 3, requiredMatches = 2, minimumScore = 58)
        val candidate = decision("UP", 72)

        assertNull(gate.observe(candidate))
        assertNotNull(gate.observe(candidate))
        gate.reset()
        assertNull(gate.observe(decision("DOWN", 57)))
        assertNull(gate.observe(decision("DOWN", 57)))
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
    fun liveAdaptiveConfigurationRequiresThreeOfFiveDirectionalReadsAtScore70() {
        val gate = SignalConsensusGate(windowSize = 5, requiredMatches = 3, minimumScore = 70)
        assertNull(gate.observe(decision("UP", 76)))
        assertNull(gate.observe(decision("UP", 78)))
        val confirmed = gate.observe(decision("UP", 74))
        assertNotNull(confirmed)
        assertEquals("UP", confirmed?.signal)
    }

    @Test
    fun liveAdaptiveConfigurationRejectsTwoOfFiveAndSubThresholdScores() {
        val gate = SignalConsensusGate(windowSize = 5, requiredMatches = 3, minimumScore = 70)
        gate.observe(decision("UP", 76))
        gate.observe(decision("UP", 78))
        assertNull(gate.bestAvailable(minimumMatches = 3))
        gate.reset()
        repeat(5) { gate.observe(decision("UP", 69)) }
        assertNull(gate.bestAvailable(minimumMatches = 3))
    }


    @Test
    fun neverCombinesSameDirectionVotesFromDifferentStrategies() {
        val gate = SignalConsensusGate(windowSize = 5, requiredMatches = 3, minimumScore = 70)
        fun vote(name: String) = decision("UP", 84, name)

        assertNull(gate.observe(vote("Alligator")))
        assertNull(gate.observe(vote("Donchian")))
        assertNull(gate.observe(vote("CHoCH")))
        assertNull(gate.bestAvailable(minimumMatches = 3))
    }

    @Test
    fun confirmsOnlyAfterTheSameStrategyRepeatsItsDirection() {
        val gate = SignalConsensusGate(windowSize = 5, requiredMatches = 3, minimumScore = 70)
        fun vote(name: String) = decision("UP", 84, name)

        assertNull(gate.observe(vote("Alligator")))
        assertNull(gate.observe(vote("Donchian")))
        assertNull(gate.observe(vote("CHoCH")))
        assertNull(gate.observe(vote("CHoCH")))
        val confirmed = gate.observe(vote("CHoCH"))

        assertNotNull(confirmed)
        assertEquals("UP", confirmed?.signal)
        assertEquals("CHoCH", confirmed?.strategyName)
        assertTrue(confirmed!!.reason.contains("ثبات المحرك والاتجاه"))
    }

    @Test
    fun liveTwoOfThreeGateNeverCombinesDifferentStrategyVotes() {
        val gate = SignalConsensusGate(windowSize = 3, requiredMatches = 2, minimumScore = 72)
        fun vote(name: String) = decision("UP", 84, name)

        assertNull(gate.observe(vote("Alligator")))
        assertNull(gate.observe(vote("Donchian")))
        assertNull(gate.observe(vote("CHoCH")))
        assertNull(gate.bestAvailable(minimumMatches = 2))

        gate.reset()
        assertNull(gate.observe(vote("CHoCH")))
        val confirmed = gate.observe(vote("CHoCH"))
        assertNotNull(confirmed)
        assertEquals("CHoCH", confirmed?.strategyName)
        assertEquals("UP", confirmed?.signal)
    }

    @Test
    fun rejectsEqualSupportFromTwoDifferentEngines() {
        val gate = SignalConsensusGate(windowSize = 5, requiredMatches = 3, minimumScore = 70)
        fun vote(engine: String) = decision("UP", 84, engine)

        assertNull(gate.observe(vote("Alligator")))
        assertNull(gate.observe(vote("Alligator")))
        assertNull(gate.observe(vote("Donchian")))
        assertNull(gate.observe(vote("Donchian")))
        assertNull(gate.observe(vote("CHoCH")))
        assertNull(gate.bestAvailable(minimumMatches = 2))
    }

    private fun decision(signal: String, score: Int, strategy: String = "Test Strategy") = IndicatorDecision(
        signal = signal,
        rsi = 60.0,
        emaTrend = "UP",
        macdTrend = "UP",
        reason = "test",
        closedCandles = 30,
        strengthScore = score,
        strategyName = strategy
    )
}
