package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperOutcomeEvaluatorTest {
    @Test
    fun upSignalWinsWhenNextCloseMovesUp() {
        assertEquals("WIN", PaperOutcomeEvaluator.evaluate("UP", 50.0, 51.2))
    }

    @Test
    fun downSignalWinsWhenNextCloseMovesDown() {
        assertEquals("WIN", PaperOutcomeEvaluator.evaluate("DOWN", 50.0, 48.8))
    }

    @Test
    fun directionAgainstNextCloseIsLoss() {
        assertEquals("LOSS", PaperOutcomeEvaluator.evaluate("UP", 50.0, 49.0))
        assertEquals("LOSS", PaperOutcomeEvaluator.evaluate("DOWN", 50.0, 51.0))
    }

    @Test
    fun pendingOutcomeIsNotMatureBeforeTargetMinuteEnds() {
        assertTrue(PaperOutcomeEvaluator.isMature(120_000L, 120_000L))
        assertTrue(!PaperOutcomeEvaluator.isMature(119_999L, 120_000L))
        assertTrue(!PaperOutcomeEvaluator.isMature(200_000L, 0L))
    }

    @Test
    fun paperOutcomeRequiresTheExactTargetCandleToBecomeTheLatestClosedBar() {
        assertTrue(PaperOutcomeEvaluator.isTargetCandleObserved(42L, 42L))
        assertTrue(!PaperOutcomeEvaluator.isTargetCandleObserved(42L, 43L))
        assertTrue(!PaperOutcomeEvaluator.isTargetCandleObserved(0L, 42L))
        assertTrue(!PaperOutcomeEvaluator.isTargetCandleObserved(42L, 0L))
    }

    @Test
    fun entryRecordedInsideTargetMinuteKeepsTheKnownTargetTrack() {
        assertEquals(
            52L,
            PaperOutcomeEvaluator.targetTrackMarkerForSignal(100L, 100L, 52L)
        )
    }

    @Test
    fun preOpenPreparationKeepsASourceMarkerForRolloverBinding() {
        assertEquals(
            -52L,
            PaperOutcomeEvaluator.targetTrackMarkerForSignal(101L, 100L, 52L)
        )
    }

    @Test
    fun invalidTrackMarkerInputsAreRejected() {
        assertEquals(null, PaperOutcomeEvaluator.targetTrackMarkerForSignal(0L, 100L, 52L))
        assertEquals(null, PaperOutcomeEvaluator.targetTrackMarkerForSignal(101L, 100L, 0L))
    }

    @Test
    fun invalidDirectionsAndNonFinitePricesCannotBecomeLosses() {
        assertEquals("INVALID", PaperOutcomeEvaluator.evaluate("SIDEWAYS", 50.0, 51.0))
        assertEquals("INVALID", PaperOutcomeEvaluator.evaluate("UP", Double.NaN, 51.0))
        assertEquals("INVALID", PaperOutcomeEvaluator.evaluate("DOWN", 50.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun unchangedNextCloseIsDraw() {
        assertEquals("DRAW", PaperOutcomeEvaluator.evaluate("UP", 50.0, 50.0))
    }
}
