package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Test

class BollingerMaAdaptiveLearnerPolicyTest {
    @Test
    fun bollingerAndMovingAverageUseTheirOwnBaseFloors() {
        assertEquals(
            ProfessionalStrategyQualityGate.baseEngineScore("MOVING_AVERAGE"),
            BollingerMaAdaptiveLearner.baseMinimumScore(MovingAverageOnlyStrategy.SETUP_KEY)
        )
        assertEquals(
            ProfessionalStrategyQualityGate.baseEngineScore("BOLLINGER"),
            BollingerMaAdaptiveLearner.baseMinimumScore(BollingerBandsOnlyStrategy.SETUP_KEY)
        )
    }

    @Test
    fun alligatorRetainsItsNativeMinimumAndUnknownSetupsUseSafeFallback() {
        assertEquals(
            M1AlligatorStrategy.MIN_SCORE,
            BollingerMaAdaptiveLearner.baseMinimumScore(M1AlligatorStrategy.SETUP_KEY)
        )
        assertEquals(56, BollingerMaAdaptiveLearner.baseMinimumScore("unknown-setup"))
    }
}
