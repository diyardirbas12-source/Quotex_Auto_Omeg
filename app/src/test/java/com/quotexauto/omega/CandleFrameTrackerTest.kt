package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleFrameTrackerTest {
    @Test
    fun keepsFormingCandleIdentityWhenItsBodyWickAndDirectionChangeAtRollover() {
        val tracker = CandleFrameTracker()
        val before = tracker.update(frame(firstIndex = 0, mutateClosedCandle = false)).candles
        val formingIdBeforeClose = before.last().trackId

        // The visible chart scrolls by one candle. The previously forming candle
        // is now closed and has changed shape and direction as its final price arrived.
        val after = tracker.update(frame(firstIndex = 1, mutateClosedCandle = true)).candles
        val previousFormingCandleAfterClose = after[after.lastIndex - 1]

        assertEquals(formingIdBeforeClose, previousFormingCandleAfterClose.trackId)
        assertTrue(after.last().trackId != formingIdBeforeClose)
    }

    private fun frame(firstIndex: Int, mutateClosedCandle: Boolean): List<VisualCandle> {
        return (firstIndex until firstIndex + 57).map { absoluteIndex ->
            val center = 100.0 + absoluteIndex * 0.02
            val x = (absoluteIndex - firstIndex) * 10
            when {
                absoluteIndex == 56 && !mutateClosedCandle -> VisualCandle(
                    x = x, open = center, high = center + 0.03,
                    low = center - 0.02, close = center + 0.005, bullish = true
                )
                absoluteIndex == 56 && mutateClosedCandle -> VisualCandle(
                    x = x, open = center, high = center + 0.03,
                    low = center - 0.02, close = center - 0.015, bullish = false
                )
                else -> VisualCandle(
                    x = x, open = center, high = center + 0.006,
                    low = center - 0.006, close = center + 0.003, bullish = true
                )
            }
        }
    }
}
