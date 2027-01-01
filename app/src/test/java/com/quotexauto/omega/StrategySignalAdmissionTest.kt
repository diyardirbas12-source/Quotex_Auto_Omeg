package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategySignalAdmissionTest {
    private fun decision(signal: String, score: Int) = IndicatorDecision(
        signal = signal,
        rsi = null,
        emaTrend = "غير مستخدم",
        macdTrend = "غير مستخدم",
        reason = "اختبار",
        closedCandles = 50,
        strengthScore = score
    )

    @Test
    fun rejectsDirectionalSignalsBelowTheSixtyFourPointFloor() {
        assertFalse(StrategySignalAdmission.canPublish(true, decision("UP", 63)))
        assertFalse(StrategySignalAdmission.canPublish(true, decision("DOWN", 60)))
    }

    @Test
    fun acceptsDirectionalSignalsAtTheSixtyFourPointFloor() {
        assertTrue(StrategySignalAdmission.canPublish(true, decision("UP", 64)))
        assertTrue(StrategySignalAdmission.canPublish(true, decision("DOWN", 85)))
    }

    @Test
    fun rejectsNonDirectionalSignalsAndUnreadyFrames() {
        assertFalse(StrategySignalAdmission.canPublish(true, decision("SCAN", 95)))
        assertFalse(StrategySignalAdmission.canPublish(false, decision("UP", 95)))
    }

    @Test
    fun postOpenConfirmationMustStillPassEveryLiveRiskGate() {
        val candidate = decision("DOWN", 92)
        assertTrue(
            StrategySignalAdmission.canConfirmEntry(true, candidate, false, false, true)
        )
        assertFalse(
            StrategySignalAdmission.canConfirmEntry(true, candidate, true, false, true)
        )
        assertFalse(
            StrategySignalAdmission.canConfirmEntry(true, candidate, false, true, true)
        )
        assertFalse(
            StrategySignalAdmission.canConfirmEntry(true, candidate, false, false, false)
        )
        assertFalse(
            StrategySignalAdmission.canConfirmEntry(false, candidate, false, false, true)
        )
    }
}
