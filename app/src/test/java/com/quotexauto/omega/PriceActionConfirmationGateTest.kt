package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceActionConfirmationGateTest {
    private val gate = PriceActionConfirmationGate()

    @Test
    fun acceptsBullishM1CandleWithStrongBodyAndHighClose() {
        val result = gate.evaluate(decision("UP"), candle(50.0, 100.0, 0.0, 70.0, true))

        assertNotNull(result.decision)
        assertEquals("UP", result.decision?.signal)
        assertEquals(72, result.decision?.strengthScore)
        assertTrue(result.reason.contains("تأكيد حركة السعر تحقق"))
    }

    @Test
    fun acceptsBearishM1CandleWithStrongBodyAndLowClose() {
        val result = gate.evaluate(decision("DOWN"), candle(70.0, 100.0, 0.0, 30.0, false))

        assertNotNull(result.decision)
        assertEquals("DOWN", result.decision?.signal)
        assertEquals(72, result.decision?.strengthScore)
    }

    @Test
    fun acceptsExactDirectionalClosePositionBoundaries() {
        val up = gate.evaluate(decision("UP"), candle(30.0, 100.0, 0.0, 55.0, true))
        val down = gate.evaluate(decision("DOWN"), candle(70.0, 100.0, 0.0, 45.0, false))

        assertNotNull(up.decision)
        assertNotNull(down.decision)
    }

    @Test
    fun rejectsSmallBodyEvenWhenCandleColorMatches() {
        val result = gate.evaluate(decision("UP"), candle(50.0, 100.0, 0.0, 58.0, true))

        assertNull(result.decision)
        assertTrue(result.reason.contains("جسم الشمعة"))
    }

    @Test
    fun rejectsBullishCandleThatDoesNotCloseInUpper55Percent() {
        val result = gate.evaluate(decision("UP"), candle(30.0, 100.0, 0.0, 52.0, true))

        assertNull(result.decision)
        assertTrue(result.reason.contains("موضع الإغلاق"))
    }

    @Test
    fun rejectsBearishCandleThatDoesNotCloseInLower45Percent() {
        val result = gate.evaluate(decision("DOWN"), candle(70.0, 100.0, 0.0, 48.0, false))

        assertNull(result.decision)
        assertTrue(result.reason.contains("موضع الإغلاق"))
    }

    @Test
    fun rejectsCandleColorThatConflictsWithSignalDirection() {
        val result = gate.evaluate(decision("UP"), candle(70.0, 100.0, 0.0, 30.0, false))

        assertNull(result.decision)
        assertTrue(result.reason.contains("لا يطابقان UP"))
    }

    @Test
    fun rejectsCandidateBelowUnchanged58PointFloor() {
        val result = gate.evaluate(decision("UP", score = 57), candle(50.0, 100.0, 0.0, 70.0, true))

        assertNull(result.decision)
        assertTrue(result.reason.contains("أقل من الحد الثابت 58/100"))
    }

    @Test
    fun rejectsMissingOrInvalidFormingCandle() {
        val missing = gate.evaluate(decision("UP"), null)
        val invalid = gate.evaluate(decision("UP"), candle(50.0, 50.0, 50.0, 50.0, true))

        assertNull(missing.decision)
        assertNull(invalid.decision)
    }

    @Test
    fun rejectsScanWithoutDirectionalEngineCandidate() {
        val result = gate.evaluate(decision("SCAN"), candle(50.0, 100.0, 0.0, 70.0, true))

        assertNull(result.decision)
        assertTrue(result.reason.contains("لا يوجد مرشح اتجاهي"))
    }

    private fun decision(signal: String, score: Int = 72) = IndicatorDecision(
        signal = signal,
        rsi = null,
        emaTrend = "غير مستخدم",
        macdTrend = "غير مستخدم",
        reason = "اختبار",
        closedCandles = 50,
        strengthScore = score,
        strategyName = "Test Strategy"
    )

    private fun candle(
        open: Double,
        high: Double,
        low: Double,
        close: Double,
        bullish: Boolean
    ) = VisualCandle(
        x = 100,
        open = open,
        high = high,
        low = low,
        close = close,
        bullish = bullish
    )
}
