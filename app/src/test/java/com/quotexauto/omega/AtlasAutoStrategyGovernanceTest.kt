package com.quotexauto.omega

import org.junit.Assert.*
import org.junit.Test

class AtlasAutoStrategyGovernanceTest {
    @Test fun autoPoolCoversAllOneHundredIndependentEnginesWithoutDuplicates() {
        val allCandidates=AutoAdaptiveTenRegime.values().flatMap(AtlasAutoStrategyPool::candidateIdsFor).distinct()
        val expected=IndependentStrategyCatalogue.all().map { it.id }.toSet()
        assertEquals(100,expected.size); assertEquals(100,allCandidates.size)
        assertEquals(expected,allCandidates.toSet())
    }
    @Test fun transitionalAndQuietMarketsStillRouteToAnIndependentFamily() {
        val trendLike = AutoAdaptiveTenMarketState(
            AutoAdaptiveTenRegime.TRANSITIONAL, efficiencyRatio = 0.46, displacementAtr = 0.72
        )
        val rangeLike = AutoAdaptiveTenMarketState(
            AutoAdaptiveTenRegime.TRANSITIONAL, efficiencyRatio = 0.30, displacementAtr = 0.48
        )
        val quietRange = AutoAdaptiveTenMarketState(
            AutoAdaptiveTenRegime.LOW_VOLATILITY, compressionRatio = 1.0
        )
        assertTrue(AtlasAutoStrategyPool.candidateIdsFor(trendLike).any {
            IndependentStrategyCatalogue.byId(it)?.family == IndependentStrategyFamily.TREND
        })
        assertTrue(AtlasAutoStrategyPool.candidateIdsFor(rangeLike).any {
            IndependentStrategyCatalogue.byId(it)?.family == IndependentStrategyFamily.RANGE
        })
        assertTrue(AtlasAutoStrategyPool.candidateIdsFor(quietRange).any {
            IndependentStrategyCatalogue.byId(it)?.family == IndependentStrategyFamily.RANGE
        })
        assertTrue(AtlasAutoStrategyPool.candidateIdsFor(
            AutoAdaptiveTenMarketState(AutoAdaptiveTenRegime.ABNORMAL_VOLATILITY)
        ).isEmpty())
    }

    @Test fun sameRegimeNeverReplacesTheCommittedOwnerWithAnotherCandidate() {
        val latch=StrategyOwnerLatch(); val enabled=setOf("T01","T02")
        assertTrue(latch.observe("EURUSD",100L,"TREND",enabled).mayChooseNewOwner)
        assertTrue(latch.commit("EURUSD",100L,"TREND","T01"))
        assertFalse(latch.commit("EURUSD",100L,"TREND","T02"))
        assertEquals("T01",latch.observe("EURUSD",101L,"TREND",enabled).strategyId)
    }
    @Test fun newRegimeRequiresTwoConsecutiveIntervalsBeforeOwnerChanges() {
        val latch=StrategyOwnerLatch(); val enabled=setOf("T01","R01")
        latch.observe("EURUSD",100L,"TREND",enabled); assertTrue(latch.commit("EURUSD",100L,"TREND","T01"))
        assertEquals(1,latch.observe("EURUSD",101L,"RANGE",enabled).pendingIntervals)
        assertEquals("T01",latch.observe("EURUSD",101L,"RANGE",enabled).strategyId)
        val changed=latch.observe("EURUSD",102L,"RANGE",enabled)
        assertNull(changed.strategyId); assertTrue(latch.commit("EURUSD",102L,"RANGE","R01"))
    }
    @Test fun pairChangeResetsOwnerAndManualDisableReleasesIt() {
        val latch=StrategyOwnerLatch()
        latch.observe("EURUSD",50L,"TREND",setOf("T01")); assertTrue(latch.commit("EURUSD",50L,"TREND","T01"))
        assertNull(latch.observe("GBPUSD",51L,"TREND",setOf("T01")).strategyId)
        assertTrue(latch.commit("GBPUSD",51L,"TREND","T01"))
        assertNull(latch.observe("GBPUSD",52L,"RANGE",emptySet()).strategyId)
    }
    @Test fun duplicateSignalFingerprintsAreSuppressedButDifferentRulesRemain() {
        val same=listOf("UP","DOWN",null,"UP","UP","DOWN","UP","DOWN","UP","DOWN","UP","DOWN")
        val diff=listOf("DOWN","UP",null,"DOWN","DOWN","UP","DOWN","UP","DOWN","UP","DOWN","UP")
        val result=StrategyDiversityGuard.distinctOrderedIds(listOf("T01","T02","R01"),mapOf("T01" to same,"T02" to same,"R01" to diff))
        assertEquals(listOf("T01","R01"),result.retainedIds); assertEquals("T01",result.suppressedBy["T02"])
    }
    @Test fun similarityAuditCountsDuplicatesAcrossDifferentFamilies() {
        val s=listOf("UP","DOWN",null,"UP","UP","DOWN","UP","DOWN","UP","DOWN","UP","DOWN")
        assertEquals(1,StrategyDiversityGuard.countSimilarPairs(listOf("T01","R01"),mapOf("T01" to s,"R01" to s)))
    }
    @Test fun sparseFingerprintsAreNotDeclaredDuplicatesWithoutEnoughEvidence() {
        assertFalse(StrategyDiversityGuard.areBehaviorallySimilar(listOf("UP",null,null,null,"DOWN",null,null),listOf("UP",null,null,null,"DOWN",null,null)))
    }
}
