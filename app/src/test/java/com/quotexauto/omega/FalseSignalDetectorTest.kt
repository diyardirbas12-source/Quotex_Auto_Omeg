package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FalseSignalDetectorTest {
    @Test
    fun blocksFailedBullishBreakoutWithUpperRejection() {
        val history = (0 until 30).map { i ->
            VisualCandle(i, 50.0, 50.10, 49.90, 50.02, true)
        }
        val trigger = VisualCandle(30, 50.02, 50.40, 50.00, 50.04, true)
        val result = FalseSignalDetector.evaluate(history, trigger, "UP")
        assertTrue(result.blocked)
        assertTrue(result.flags.any { it.contains("فشل") || it.contains("رفض") })
    }

    @Test
    fun doesNotBlockAlignedCandleWithoutFalseBreakEvidence() {
        val history = (0 until 30).map { i ->
            val open = 49.8 + i * 0.01
            val close = open + 0.04
            VisualCandle(i, open, close + 0.02, open - 0.01, close, true)
        }
        val trigger = VisualCandle(30, 50.10, 50.24, 50.09, 50.22, true)
        assertFalse(FalseSignalDetector.evaluate(history, trigger, "UP").blocked)
    }
}
