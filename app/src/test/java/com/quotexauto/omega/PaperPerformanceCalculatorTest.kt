package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperPerformanceCalculatorTest {
    @Test
    fun expectedValueUsesTheActualConfiguredNetPayoutAndDecisiveOutcomes() {
        val metrics = PaperPerformanceCalculator.calculate(
            listOf("WIN", "WIN", "WIN", "LOSS", "LOSS", "DRAW"),
            netPayoutRatio = 0.80
        )
        assertEquals(3, metrics.wins)
        assertEquals(2, metrics.losses)
        assertEquals(1, metrics.draws)
        assertEquals(60.0, metrics.winRatePercent!!, 0.0001)
        assertEquals(0.40, metrics.realizedNetUnits!!, 0.0001)
        assertEquals(0.08, metrics.expectedValuePerStake!!, 0.0001)
    }

    @Test
    fun maximumLosingStreakCountsConsecutiveLossesAndResetsOnWinOrDraw() {
        val metrics = PaperPerformanceCalculator.calculate(
            listOf("LOSS", "LOSS", "WIN", "LOSS", "DRAW", "LOSS", "LOSS", "LOSS"),
            0.80
        )
        assertEquals(3, metrics.maximumLosingStreak)
    }

    @Test
    fun expectedValueIsNotInventedWhenPayoutHasNotBeenConfigured() {
        val metrics = PaperPerformanceCalculator.calculate(listOf("WIN", "LOSS"), null)
        assertNull(metrics.expectedValuePerStake)
        assertNull(metrics.realizedNetUnits)
    }

    @Test
    fun invalidPayoutDoesNotProduceExpectedValue() {
        val metrics = PaperPerformanceCalculator.calculate(listOf("WIN", "LOSS"), Double.NaN)
        assertNull(metrics.expectedValuePerStake)
        assertTrue(metrics.decisiveSamples == 2)
    }
}
