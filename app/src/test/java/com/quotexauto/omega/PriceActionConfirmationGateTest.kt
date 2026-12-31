package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceActionConfirmationGateTest {
    private val gate = PriceActionConfirmationGate()

    @Test
    fun acceptsBullishPressureEvenWhenOneOfThreeCandlesIsBearish() {
        val result = gate.evaluate(
            decision("UP"),
            listOf(
                candle(50.0, 60.0),
                candle(60.0, 68.0),
                candle(68.0, 66.0)
            )
        )

        assertNotNull(result.decision)
        assertEquals("UP", result.decision?.signal)
        assertEquals(80, result.decision?.strengthScore)
        assertEquals(0.8, result.directionalPressure!!, 1e-9)
        assertTrue(result.reason.contains("آخر 3 شموع M1 مغلقة"))
    }

    @Test
    fun acceptsBearishPressureEvenWhenOneOfThreeCandlesIsBullish() {
        val result = gate.evaluate(
            decision("DOWN"),
            listOf(
                candle(70.0, 60.0),
                candle(60.0, 64.0),
                candle(64.0, 54.0)
            )
        )

        assertNotNull(result.decision)
        assertEquals("DOWN", result.decision?.signal)
        assertEquals(-16.0 / 24.0, result.directionalPressure!!, 1e-9)
    }

    @Test
    fun acceptsExactPositivePressureBoundary() {
        val result = gate.evaluate(
            decision("UP"),
            listOf(
                candle(50.0, 55.0),
                candle(55.0, 52.0),
                candle(52.0, 52.0)
            )
        )

        assertNotNull(result.decision)
        assertEquals(0.25, result.directionalPressure!!, 1e-9)
    }

    @Test
    fun acceptsDirectionalPressureAtTheNewEighteenPercentFloor() {
        val result = gate.evaluate(
            decision("UP"),
            listOf(
                candle(50.0, 55.9),
                candle(55.9, 51.8),
                candle(51.8, 51.8)
            )
        )

        assertNotNull(result.decision)
        assertEquals(0.18, result.directionalPressure!!, 1e-8)
    }

    @Test
    fun rejectsWeakPressureBelowThreshold() {
        val result = gate.evaluate(
            decision("UP"),
            listOf(
                candle(50.0, 54.0),
                candle(54.0, 51.0),
                candle(51.0, 51.0)
            )
        )

        assertNull(result.decision)
        assertEquals(1.0 / 7.0, result.directionalPressure!!, 1e-9)
        assertTrue(result.reason.contains("تأكيد الضغط مرفوض"))
    }

    @Test
    fun rejectsPressureOppositeToEngineDirection() {
        val result = gate.evaluate(
            decision("UP"),
            listOf(
                candle(70.0, 60.0),
                candle(60.0, 64.0),
                candle(64.0, 54.0)
            )
        )

        assertNull(result.decision)
        assertTrue(result.reason.contains("اتجاه UP"))
    }

    @Test
    fun onlyLastThreeClosedCandlesAreUsed() {
        val result = gate.evaluate(
            decision("UP"),
            listOf(
                candle(100.0, 0.0),
                candle(50.0, 60.0),
                candle(60.0, 68.0),
                candle(68.0, 66.0)
            )
        )

        assertNotNull(result.decision)
        assertEquals(0.8, result.directionalPressure!!, 1e-9)
    }

    @Test
    fun rejectsFewerThanThreeClosedCandles() {
        val result = gate.evaluate(
            decision("UP"),
            listOf(candle(50.0, 60.0), candle(60.0, 68.0))
        )

        assertNull(result.decision)
        assertTrue(result.reason.contains("آخر 3 شموع M1 مغلقة"))
    }

    @Test
    fun rejectsInvalidOhlcData() {
        val invalid = VisualCandle(
            x = 30,
            open = 50.0,
            high = 45.0,
            low = 40.0,
            close = 55.0,
            bullish = true
        )
        val result = gate.evaluate(
            decision("UP"),
            listOf(candle(50.0, 60.0), candle(60.0, 68.0), invalid)
        )

        assertNull(result.decision)
        assertTrue(result.reason.contains("OHLC"))
    }

    @Test
    fun rejectsCandidateBelow75PointFloor() {
        val result = gate.evaluate(
            decision("UP", score = 74),
            listOf(candle(50.0, 60.0), candle(60.0, 68.0), candle(68.0, 66.0))
        )

        assertNull(result.decision)
        assertTrue(result.reason.contains("أقل من الحد الثابت 75/100"))
    }

    @Test
    fun rejectsScanWithoutDirectionalEngineCandidate() {
        val result = gate.evaluate(
            decision("SCAN"),
            listOf(candle(50.0, 60.0), candle(60.0, 68.0), candle(68.0, 66.0))
        )

        assertNull(result.decision)
        assertTrue(result.reason.contains("لا يوجد مرشح اتجاهي"))
    }

    private fun decision(signal: String, score: Int = 80) = IndicatorDecision(
        signal = signal,
        rsi = null,
        emaTrend = "غير مستخدم",
        macdTrend = "غير مستخدم",
        reason = "اختبار",
        closedCandles = 50,
        strengthScore = score,
        strategyName = "Test Strategy"
    )

    private fun candle(open: Double, close: Double): VisualCandle {
        val high = maxOf(open, close) + 2.0
        val low = minOf(open, close) - 2.0
        return VisualCandle(
            x = 100,
            open = open,
            high = high,
            low = low,
            close = close,
            bullish = close > open
        )
    }
}
