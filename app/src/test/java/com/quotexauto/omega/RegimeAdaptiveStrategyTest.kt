package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class RegimeAdaptiveStrategyTest {
    @Test
    fun detectsBullishDonchianBreakout() {
        val bars = rangeBars().toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = last.copy(
            open = 100.05, high = 101.10, low = 100.00, close = 100.92, bullish = true
        )
        val vote = RegimeAdaptiveStrategy.evaluate(bars)
        assertEquals("UP", vote.direction)
        assertTrue(vote.setup.contains("اختراق صاعد"))
        assertTrue(vote.strength in 0.54..0.94)
    }

    @Test
    fun detectsBearishDonchianBreakout() {
        val bars = rangeBars().toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = last.copy(
            open = 100.05, high = 100.10, low = 99.00, close = 99.12, bullish = false
        )
        val vote = RegimeAdaptiveStrategy.evaluate(bars)
        assertEquals("DOWN", vote.direction)
        assertTrue(vote.setup.contains("اختراق هابط"))
    }

    @Test
    fun doesNotInventASecondVoteForShortHistory() {
        val vote = RegimeAdaptiveStrategy.evaluate(rangeBars().take(8))
        assertNull(vote.direction)
    }

    private fun rangeBars(): List<VisualCandle> =
        (0 until 16).map { index ->
            val close = 100.0 + sin(index * 0.7) * 0.06
            val open = if (index == 0) 100.0 else 100.0 + sin((index - 1) * 0.7) * 0.06
            VisualCandle(
                x = index,
                open = open,
                high = max(open, close) + 0.06,
                low = min(open, close) - 0.06,
                close = close,
                bullish = close >= open
            )
        }
}
