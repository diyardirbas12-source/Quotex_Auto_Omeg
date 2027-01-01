package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AtlasAutoStrategyGovernanceTest {
    @Test
    fun autoPoolCoversAllOneHundredIndependentEnginesWithoutDuplicates() {
        val allCandidates = AutoAdaptiveTenRegime.values()
            .flatMap(AtlasAutoStrategyPool::candidateIdsFor)
            .distinct()
        val expected = IndependentStrategyCatalogue.all().map { it.id }.toSet()

        assertEquals(100, expected.size)
        assertEquals(100, allCandidates.size)
        assertEquals(100, allCandidates.distinct().size)
        assertEquals(expected, allCandidates.toSet())
    }

    @Test
    fun sameRegimeNeverReplacesTheCommittedOwnerWithAnotherCandidate() {
        val latch = StrategyOwnerLatch()
        val enabled = setOf("T01", "T02")

        assertTrue(latch.observe("EURUSD", 100L, "TREND", enabled).mayChooseNewOwner)
        assertTrue(latch.commit("EURUSD", 100L, "TREND", "T01"))
        assertFalse(latch.commit("EURUSD", 100L, "TREND", "T02"))
        assertEquals("T01", latch.observe("EURUSD", 101L, "TREND", enabled).strategyId)
        assertEquals("T01", latch.observe("EURUSD", 102L, "TREND", enabled).strategyId)
    }

    @Test
    fun newRegimeMustPersistAcrossTwoConsecutiveIntervalsBeforeOwnerChanges() {
        val latch = StrategyOwnerLatch()
        val enabled = setOf("T01", "R01")

        latch.observe("EURUSD", 100L, "TREND", enabled)
        assertTrue(latch.commit("EURUSD", 100L, "TREND", "T01"))

        val firstRangeRead = latch.observe("EURUSD", 101L, "RANGE", enabled)
        assertEquals("T01", firstRangeRead.strategyId)
        assertEquals(1, firstRangeRead.pendingIntervals)
        assertTrue(firstRangeRead.pendingRegime != null)

        val repeatedSameMinute = latch.observe("EURUSD", 101L, "RANGE", enabled)
        assertEquals("T01", repeatedSameMinute.strategyId)
        assertEquals(1, repeatedSameMinute.pendingIntervals)

        val confirmedRange = latch.observe("EURUSD", 102L, "RANGE", enabled)
        assertNull(confirmedRange.strategyId)
        assertTrue(confirmedRange.mayChooseNewOwner)
        assertTrue(latch.commit("EURUSD", 102L, "RANGE", "R01"))
        assertEquals("R01", latch.observe("EURUSD", 103L, "RANGE", enabled).strategyId)
    }

    @Test
    fun pairChangeResetsOwnerAndManualDisableReleasesIt() {
        val latch = StrategyOwnerLatch()
        latch.observe("EURUSD", 50L, "TREND", setOf("T01"))
        assertTrue(latch.commit("EURUSD", 50L, "TREND", "T01"))

        assertNull(latch.observe("GBPUSD", 51L, "TREND", setOf("T01")).strategyId)
        assertTrue(latch.commit("GBPUSD", 51L, "TREND", "T01"))

        val disabled = latch.observe("GBPUSD", 52L, "RANGE", emptySet())
        assertNull(disabled.strategyId)
        assertTrue(disabled.mayChooseNewOwner)
    }

    @Test
    fun duplicateSignalFingerprintsAreSuppressedButDifferentRulesRemain() {
        val same = listOf(
            "UP", "DOWN", null, "UP", "UP", "DOWN", "UP", "DOWN",
            "UP", "DOWN", "UP", "DOWN"
        )
        val different = listOf(
            "DOWN", "UP", null, "DOWN", "DOWN", "UP", "DOWN", "UP",
            "DOWN", "UP", "DOWN", "UP"
        )
        val result = StrategyDiversityGuard.distinctOrderedIds(
            listOf("T01", "T02", "R01"),
            mapOf("T01" to same, "T02" to same, "R01" to different)
        )

        assertEquals(listOf("T01", "R01"), result.retainedIds)
        assertEquals("T01", result.suppressedBy["T02"])
    }

    @Test
    fun sparseFingerprintsAreNotDeclaredDuplicatesWithoutEnoughEvidence() {
        val sparse = listOf("UP", null, null, null, "DOWN", null, null)
        assertFalse(StrategyDiversityGuard.areBehaviorallySimilar(sparse, sparse))
    }
}
