package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleFrameTrackerTest {
    @Test
    fun carriesPreviousFormingTrackToNewestClosedCandleAfterVerifiedRollover() {
        val tracker = CandleFrameTracker()
        val before = tracker.update(frame(firstIndex = 0, mutateCandle56 = false), 10L).candles
        val oldFormingId = before.last().trackId
        val guard = ChartMinuteAlignmentGuard()

        assertFalse(guard.observe(
            10L,
            before[before.lastIndex - 1].trackId,
            before.last().trackId
        ))

        // The chart scrolls by one candle and the former live candle finalizes.
        val rollover = tracker.update(frame(firstIndex = 1, mutateCandle56 = true), 11L)
        val after = rollover.candles
        val newestClosed = after[after.lastIndex - 1]

        assertTrue(rollover.verifiedRollover)
        assertEquals(oldFormingId, newestClosed.trackId)
        assertTrue(after.last().trackId != oldFormingId)
        assertTrue(
            guard.observe(
                11L,
                newestClosed.trackId,
                after.last().trackId,
                rolloverVerifiedByTracker = rollover.verifiedRollover
            )
        )
        assertTrue(guard.isAlignedFor(11L))
    }

    @Test
    fun requiresTwoFreshVisualReadsOfTheCurrentCandlePairAfterClockAdvance() {
        val tracker = CandleFrameTracker()
        val before = tracker.update(frame(firstIndex = 0, mutateCandle56 = false), 20L).candles
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(
            20L,
            before[before.lastIndex - 1].trackId,
            before.last().trackId
        ))

        val unchanged = tracker.update(frame(firstIndex = 0, mutateCandle56 = false), 21L).candles
        assertEquals(before.last().trackId, unchanged.last().trackId)
        assertFalse(guard.observe(
            21L,
            unchanged[unchanged.lastIndex - 1].trackId,
            unchanged.last().trackId
        ))
        assertFalse(guard.isAlignedFor(21L))

        // A second fresh screenshot carrying the same valid closed/forming pair
        // is enough to establish that the current chart frame is readable.
        assertTrue(guard.observe(
            21L,
            unchanged[unchanged.lastIndex - 1].trackId,
            unchanged.last().trackId
        ))
        assertTrue(guard.isAlignedFor(21L))
    }

    @Test
    fun retriesRolloverWhenClockAdvancesBeforeTheChartDrawsTheNewCandle() {
        val tracker = CandleFrameTracker()
        val before = tracker.update(frame(firstIndex = 0, mutateCandle56 = false), 25L).candles
        val oldFormingId = before.last().trackId
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(
            25L,
            before[before.lastIndex - 1].trackId,
            before.last().trackId
        ))

        val stale = tracker.update(frame(firstIndex = 0, mutateCandle56 = false), 26L).candles
        assertFalse(guard.observe(
            26L,
            stale[stale.lastIndex - 1].trackId,
            stale.last().trackId
        ))

        // The chart finally advances, but the synchronized clock is still in minute 26.
        val rolledResult = tracker.update(frame(firstIndex = 1, mutateCandle56 = true), 26L)
        val rolled = rolledResult.candles
        assertTrue(rolledResult.verifiedRollover)
        assertEquals(oldFormingId, rolled[rolled.lastIndex - 1].trackId)
        assertTrue(
            guard.observe(
                26L,
                rolled[rolled.lastIndex - 1].trackId,
                rolled.last().trackId,
                rolloverVerifiedByTracker = rolledResult.verifiedRollover
            )
        )
    }

    @Test
    fun keepsTheLiveCandleIdStableAcrossLargeShapeChangesWithinOneMinute() {
        val tracker = CandleFrameTracker()
        val first = tracker.update(frame(firstIndex = 0, mutateCandle56 = false), 30L).candles
        val liveId = first.last().trackId
        val changed = tracker.update(frame(firstIndex = 0, mutateCandle56 = true), 30L).candles
        assertEquals(liveId, changed.last().trackId)
    }

    @Test
    fun recognizesRolloverAfterChartVerticalTranslationAndScaleChange() {
        val tracker = CandleFrameTracker()
        val before = tracker.update(frame(firstIndex = 0, mutateCandle56 = false), 35L).candles
        val oldFormingId = before.last().trackId
        val rescaled = frame(firstIndex = 1, mutateCandle56 = true).map { candle ->
            candle.copy(
                open = 500.0 + candle.open * 2.7,
                high = 500.0 + candle.high * 2.7,
                low = 500.0 + candle.low * 2.7,
                close = 500.0 + candle.close * 2.7
            )
        }

        val result = tracker.update(rescaled, 36L)

        assertTrue(result.verifiedRollover)
        assertEquals(oldFormingId, result.candles[result.candles.lastIndex - 1].trackId)
        assertTrue(result.candles.last().trackId != oldFormingId)
    }

    @Test
    fun identicalStaticChartIsNotMistakenForAOneBarScroll() {
        val tracker = CandleFrameTracker()
        tracker.update(repeatedCandles(0), 45L)
        val result = tracker.update(repeatedCandles(0), 46L)
        assertTrue(!result.verifiedRollover)
    }

    @Test
    fun keepsPreRolloverBaselineWhenFirstPostBoundaryFrameIsPartial() {
        val tracker = CandleFrameTracker()
        val before = tracker.update(frame(firstIndex = 0, mutateCandle56 = false), 60L).candles
        val oldFormingId = before.last().trackId

        // The first post-boundary screenshot detects too few candles to prove
        // a rollover. The old 57-candle baseline must survive this partial frame.
        val partial = frame(firstIndex = 1, mutateCandle56 = true).take(3)
        val firstAttempt = tracker.update(partial, 61L)
        assertFalse(firstAttempt.verifiedRollover)

        // A later frame in the same minute has a complete chart. Verification
        // must still use the pre-boundary sequence, not the partial frame.
        val completed = tracker.update(frame(firstIndex = 1, mutateCandle56 = true), 61L)
        assertTrue(completed.verifiedRollover)
        assertEquals(oldFormingId, completed.candles[completed.candles.lastIndex - 1].trackId)
        assertTrue(completed.candles.last().trackId != oldFormingId)
    }

    @Test
    fun keepsPreRolloverBaselineWhenFirstPostBoundaryFrameDetectsNoCandles() {
        val tracker = CandleFrameTracker()
        val before = tracker.update(frame(firstIndex = 0, mutateCandle56 = false), 65L).candles
        val oldFormingId = before.last().trackId

        val emptyFrame = tracker.update(emptyList(), 66L)
        assertFalse(emptyFrame.verifiedRollover)

        val completed = tracker.update(frame(firstIndex = 1, mutateCandle56 = true), 66L)
        assertTrue(completed.verifiedRollover)
        assertEquals(oldFormingId, completed.candles[completed.candles.lastIndex - 1].trackId)
    }

    private fun repeatedCandles(firstIndex: Int): List<VisualCandle> =
        (firstIndex until firstIndex + 57).map { absoluteIndex ->
            VisualCandle(
                x = (absoluteIndex - firstIndex) * 10,
                open = 100.0,
                high = 100.05,
                low = 99.95,
                close = 100.01,
                bullish = true
            )
        }

    private fun frame(firstIndex: Int, mutateCandle56: Boolean): List<VisualCandle> =
        (firstIndex until firstIndex + 57).map { absoluteIndex ->
            val center = 100.0 + absoluteIndex * 0.02
            val x = (absoluteIndex - firstIndex) * 10
            when {
                absoluteIndex == 56 && !mutateCandle56 -> VisualCandle(
                    x = x, open = center, high = center + 0.03,
                    low = center - 0.02, close = center + 0.005, bullish = true
                )
                absoluteIndex == 56 && mutateCandle56 -> VisualCandle(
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
