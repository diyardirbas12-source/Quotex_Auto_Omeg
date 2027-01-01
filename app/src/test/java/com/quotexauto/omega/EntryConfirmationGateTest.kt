package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryConfirmationGateTest {
    private val target = 100L
    private val boundary = target * 60_000L

    @Test
    fun confirmsOnlyAfterThreeFreshAlignedFramesAfterTheTargetMinuteStarts() {
        val gate = EntryConfirmationGate()
        val first = gate.observe("EURUSD|AUTO|Alligator", target, "UP", 1, boundary + 1_500L, candle(50.0, 62.0))
        val second = gate.observe("EURUSD|AUTO|Alligator", target, "UP", 2, boundary + 1_800L, candle(50.0, 62.0))
        val third = gate.observe("EURUSD|AUTO|Alligator", target, "UP", 3, boundary + 2_100L, candle(50.0, 62.0))

        assertEquals(EntryConfirmationStatus.WAITING, first.status)
        assertEquals(EntryConfirmationStatus.WAITING, second.status)
        assertEquals(EntryConfirmationStatus.CONFIRMED, third.status)
        assertTrue(third.reason.contains("بعد بداية شمعة الهدف"))
    }

    @Test
    fun neverConfirmsBeforeTheTargetMinuteStarts() {
        val gate = EntryConfirmationGate()
        val result = gate.observe("EURUSD|AUTO|Alligator", target, "DOWN", 1, boundary - 1L, candle(62.0, 50.0))
        assertEquals(EntryConfirmationStatus.WAITING, result.status)
    }

    @Test
    fun cancelsWhenTwoFreshFramesShowStrongOppositePressure() {
        val gate = EntryConfirmationGate()
        val first = gate.observe("EURUSD|AUTO|Alligator", target, "DOWN", 1, boundary + 1_500L, candle(50.0, 65.0))
        val second = gate.observe("EURUSD|AUTO|Alligator", target, "DOWN", 2, boundary + 1_800L, candle(50.0, 65.0))

        assertEquals(EntryConfirmationStatus.WAITING, first.status)
        assertEquals(EntryConfirmationStatus.CANCELLED, second.status)
        assertTrue(second.reason.contains("بعكس اتجاه المرشح"))
    }

    @Test
    fun cancelsWhenTheConfirmationDeadlineExpires() {
        val gate = EntryConfirmationGate()
        val result = gate.observe("EURUSD|AUTO|Alligator", target, "UP", 1, boundary + 6_001L, null)
        assertEquals(EntryConfirmationStatus.CANCELLED, result.status)
    }

    @Test
    fun duplicateFramesDoNotIncreaseTheConfirmationCount() {
        val gate = EntryConfirmationGate()
        gate.observe("EURUSD|AUTO|Alligator", target, "UP", 1, boundary + 1_500L, candle(50.0, 62.0))
        val duplicate = gate.observe("EURUSD|AUTO|Alligator", target, "UP", 1, boundary + 1_800L, candle(50.0, 62.0))
        assertEquals(EntryConfirmationStatus.WAITING, duplicate.status)
        assertEquals(1, duplicate.observations)
    }

    @Test
    fun weakBodyCannotConfirmAnEntry() {
        val gate = EntryConfirmationGate()
        val weak = candle(50.0, 52.0)
        val a = gate.observe("EURUSD|AUTO|Alligator", target, "UP", 1, boundary + 1_500L, weak)
        val b = gate.observe("EURUSD|AUTO|Alligator", target, "UP", 2, boundary + 1_800L, weak)
        assertFalse(a.status == EntryConfirmationStatus.CONFIRMED)
        assertFalse(b.status == EntryConfirmationStatus.CONFIRMED)
    }

    @Test
    fun aChangedScopeStartsASeparateConfirmationSequence() {
        val gate = EntryConfirmationGate()
        gate.observe("EURUSD|AUTO|Alligator", target, "UP", 1, boundary + 1_500L, candle(50.0, 62.0))
        val changed = gate.observe("GBPUSD|AUTO|Alligator", target, "UP", 2, boundary + 1_800L, candle(50.0, 62.0))
        assertEquals(EntryConfirmationStatus.WAITING, changed.status)
        assertEquals(1, changed.observations)
    }

    private fun candle(open: Double, close: Double): VisualCandle {
        val high = maxOf(open, close) + 2.0
        val low = minOf(open, close) - 2.0
        return VisualCandle(
            x = 120,
            open = open,
            high = high,
            low = low,
            close = close,
            bullish = close > open
        )
    }
}
