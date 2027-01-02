package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MinuteAutoSelectionLatchTest {
    private fun selection(id: String?, name: String?): AtlasAutoSelectionResult =
        AtlasAutoSelectionResult(
            option = if (id == null || name == null) null else AtlasStrategyOption(
                id = id,
                name = name,
                category = "اتجاه",
                description = "test"
            ),
            marketRegime = "TREND",
            setupScore = 80,
            historicalSamples = 24,
            explanation = "test"
        )

    @Test
    fun firstValidEngineRemainsSelectedForTheWholeM1Interval() {
        val latch = MinuteAutoSelectionLatch()
        val first = selection("EMA_TREND", "EMA Trend")
        val laterDifferent = selection("ALLIGATOR", "Alligator")

        assertSame(first, latch.lock("EURUSD", 100L, first))
        assertSame(first, latch.current("EURUSD", 100L))
        assertSame(first, latch.lock("EURUSD", 100L, laterDifferent))
        assertEquals("EMA_TREND", latch.current("EURUSD", 100L)?.option?.id)
    }

    @Test
    fun nextMinuteCanChooseANewEngine() {
        val latch = MinuteAutoSelectionLatch()
        val first = selection("EMA_TREND", "EMA Trend")
        val next = selection("ALLIGATOR", "Alligator")

        latch.lock("EURUSD", 100L, first)
        assertSame(next, latch.lock("EURUSD", 101L, next))
        assertEquals("ALLIGATOR", latch.current("EURUSD", 101L)?.option?.id)
        assertNull(latch.current("EURUSD", 100L))
    }

    @Test
    fun targetSelectionRemainsLockedThroughPublicationTailAndMinuteRollover() {
        val latch = MinuteAutoSelectionLatch()
        val prepared = selection("ALLIGATOR", "Alligator")

        val targetInterval = StrategySelectionInterval.forFrame(
            currentIntervalId = 100L,
            remainingMillisToBoundary = 5_800L
        )
        assertEquals(101L, targetInterval)
        assertSame(prepared, latch.lock("EURUSD", targetInterval, prepared))

        // The publish window has closed, but the finalization tail is still
        // inside the target-selection window.
        val finalizationTailInterval = StrategySelectionInterval.forFrame(
            currentIntervalId = 100L,
            remainingMillisToBoundary = 2_000L
        )
        assertEquals(targetInterval, finalizationTailInterval)
        assertSame(prepared, latch.current("EURUSD", finalizationTailInterval))

        // At the next minute open, target interval 101 becomes current interval 101.
        val openingInterval = StrategySelectionInterval.forFrame(
            currentIntervalId = 101L,
            remainingMillisToBoundary = 60_000L
        )
        assertEquals(targetInterval, openingInterval)
        assertSame(prepared, latch.current("EURUSD", openingInterval))
    }

    @Test
    fun framesOutsideTheFinalSixSecondsKeepTheCurrentMinuteKey() {
        assertEquals(
            100L,
            StrategySelectionInterval.forFrame(
                currentIntervalId = 100L,
                remainingMillisToBoundary = 7_000L
            )
        )
    }

    @Test
    fun finalBoundaryMillisecondsStillUseTheNextTargetMinute() {
        assertEquals(
            101L,
            StrategySelectionInterval.forFrame(100L, remainingMillisToBoundary = 1L)
        )
        assertEquals(
            101L,
            StrategySelectionInterval.forFrame(100L, remainingMillisToBoundary = 4_500L)
        )
    }

    @Test
    fun pairChangeCannotReusePreviousPairSelection() {
        val latch = MinuteAutoSelectionLatch()
        val first = selection("EMA_TREND", "EMA Trend")
        val second = selection("BOLLINGER", "Bollinger")

        latch.lock("EURUSD", 100L, first)
        assertNull(latch.current("GBPUSD", 100L))
        assertSame(second, latch.lock("GBPUSD", 100L, second))
        assertEquals("BOLLINGER", latch.current("GBPUSD", 100L)?.option?.id)
    }

    @Test
    fun emptySelectionIsNotLockedAndAllowsLaterCandidate() {
        val latch = MinuteAutoSelectionLatch()
        val wait = selection(null, null)
        val valid = selection("SUPERTREND", "Supertrend")

        assertSame(wait, latch.lock("EURUSD", 200L, wait))
        assertNull(latch.current("EURUSD", 200L))
        assertSame(valid, latch.lock("EURUSD", 200L, valid))
        assertEquals("SUPERTREND", latch.current("EURUSD", 200L)?.option?.id)
    }

    @Test
    fun resetAllowsASelectionToBeRebuilt() {
        val latch = MinuteAutoSelectionLatch()
        val first = selection("EMA_TREND", "EMA Trend")
        val second = selection("BOLLINGER", "Bollinger")

        latch.lock("EURUSD", 100L, first)
        latch.reset()
        assertNull(latch.current("EURUSD", 100L))
        assertSame(second, latch.lock("EURUSD", 100L, second))
        assertTrue(latch.current("EURUSD", 100L)?.option != null)
    }
}
