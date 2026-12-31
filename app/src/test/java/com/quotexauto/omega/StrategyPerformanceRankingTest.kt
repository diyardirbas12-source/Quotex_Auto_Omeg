package com.quotexauto.omega

import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyPerformanceRankingTest {
    @Test
    fun wilsonLowerBoundIsConservativeAndMonotonicForFixedSampleSize() {
        val weak = StrategyPerformanceRanking.wilsonLowerBound(14, 25)
        val stronger = StrategyPerformanceRanking.wilsonLowerBound(19, 25)
        val perfect = StrategyPerformanceRanking.wilsonLowerBound(25, 25)
        assertTrue(weak in 0.0..1.0)
        assertTrue(stronger > weak)
        assertTrue(perfect > stronger)
        assertTrue(perfect < 1.0)
    }

    @Test
    fun eightyPercentTargetRequiresEnoughEvidenceAndConservativeLowerBound() {
        assertTrue(StrategyPerformanceRanking.hasConservativeEightyPercentEvidence(25, 25))
        assertTrue(!StrategyPerformanceRanking.hasConservativeEightyPercentEvidence(20, 25))
        assertTrue(!StrategyPerformanceRanking.hasConservativeEightyPercentEvidence(10, 10))
    }

    @Test
    fun localizedAndLegacyRegimeLabelsShareCanonicalPerformanceBuckets() {
        assertTrue(
            StrategyPerformanceRanking.canonicalMarketRegime("اتجاه واضح") ==
                StrategyPerformanceRanking.canonicalMarketRegime("اتجاه هابط")
        )
        assertTrue(
            StrategyPerformanceRanking.canonicalMarketRegime("سوق عرضي") ==
                StrategyPerformanceRanking.canonicalMarketRegime("RANGE")
        )
        assertTrue(
            StrategyPerformanceRanking.canonicalMarketRegime("انعكاس / فشل اختراق") == "REVERSAL"
        )
        assertTrue(
            StrategyPerformanceRanking.canonicalMarketRegime("اختراق / توسع نطاق") == "BREAKOUT"
        )
    }

    @Test
    fun invalidOrEmptySamplesNeverCreateEvidence() {
        assertTrue(StrategyPerformanceRanking.wilsonLowerBound(0, 0) == 0.0)
        assertTrue(StrategyPerformanceRanking.wilsonLowerBound(7, 5) == 0.0)
        assertTrue(StrategyPerformanceRanking.wilsonLowerBound(-1, 10) == 0.0)
    }
}
