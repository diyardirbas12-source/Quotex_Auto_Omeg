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
    fun keepsStrategyIssuedSignalsBelowTheFormerGlobalScoreFloor() {
        assertTrue(StrategySignalAdmission.canPublish(true, decision("UP", 64)))
        assertTrue(StrategySignalAdmission.canPublish(true, decision("DOWN", 56)))
    }

    @Test
    fun rejectsNonDirectionalSignalsAndUnreadyFrames() {
        assertFalse(StrategySignalAdmission.canPublish(true, decision("SCAN", 95)))
        assertFalse(StrategySignalAdmission.canPublish(false, decision("UP", 95)))
    }
}
