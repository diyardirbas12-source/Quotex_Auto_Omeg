package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoStrategySelectorTest {
    private fun candidate(direction: String, score: Int, name: String) =
        M1AlligatorStrategy.waitDecision("test candidate", 50).copy(
            signal = direction,
            strengthScore = score,
            strategyName = name
        )

    private fun m4(direction: String, score: Int = 76) =
        M1AlligatorStrategy.waitDecision("test M4", 24).copy(
            signal = direction,
            strengthScore = score,
            overallTrend = "M4 $direction",
            marketRegime = "M4 directional"
        )

    @Test
    fun strongOpposingStrategiesVetoInsteadOfChoosingTheHighestScore() {
        val result = TwoStrategySelector.select(
            a = candidate("UP", 90, "Alligator"),
            b = candidate("DOWN", 96, "Donchian"),
            m4 = m4("UP")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("تعارض"))
        assertTrue(result.strategyConsensus.contains("Alligator"))
        assertTrue(result.strategyConsensus.contains("Donchian"))
    }

    @Test
    fun strongM1CandidateOpposingM4IsRejected() {
        val result = TwoStrategySelector.select(
            a = candidate("UP", 94, "Alligator"),
            b = candidate("SCAN", 0, "Donchian"),
            m4 = m4("DOWN")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("M4"))
    }

    @Test
    fun strongestCandidateIsSelectedWhenEveryStrongCandidateAgreesWithM4() {
        val result = TwoStrategySelector.select(
            a = candidate("UP", 86, "Alligator"),
            b = candidate("UP", 93, "Donchian"),
            m4 = m4("UP")
        )
        assertEquals("UP", result.signal)
        assertEquals(93, result.strengthScore)
        assertEquals("Donchian", result.strategyName)
        assertTrue(result.strategyConsensus.contains("لا يوجد مرشح قوي معاكس"))
    }

    @Test
    fun weakOppositeCandidateDoesNotVetoAQualifiedCandidate() {
        val result = TwoStrategySelector.select(
            a = candidate("UP", 92, "Alligator"),
            b = candidate("DOWN", 79, "Donchian"),
            m4 = m4("UP")
        )
        assertEquals("UP", result.signal)
        assertEquals("Alligator", result.strategyName)
    }

    @Test
    fun refusesSignalWhenM4ContextIsNotStrongEnough() {
        val result = TwoStrategySelector.select(
            a = candidate("UP", 99, "Alligator"),
            b = candidate("UP", 98, "Donchian"),
            m4 = m4("UP", 60)
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("غير حاسم"))
    }
}
