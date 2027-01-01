package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalReplayJournalTest {
    @Test
    fun replayOutcomeUsesTargetCandleDirection() {
        val target = VisualCandle(1, 10.0, 10.8, 9.9, 10.7, true)
        assertEquals("WIN", SignalReplayJournal.evaluateReplayOutcome("UP", target))
        assertEquals("LOSS", SignalReplayJournal.evaluateReplayOutcome("DOWN", target))
    }

    @Test
    fun targetTrackCanOnlyBindInsideTheExactTargetMinute() {
        assertEquals(
            22L,
            PaperOutcomeEvaluator.targetTrackForInterval(
                expectedIntervalId = 900L,
                observedIntervalId = 900L,
                sourceTrackId = 21L,
                formingTrackId = 22L
            )
        )
        assertNull(
            PaperOutcomeEvaluator.targetTrackForInterval(900L, 901L, 21L, 22L)
        )
        assertNull(
            PaperOutcomeEvaluator.targetTrackForInterval(900L, 900L, 22L, 22L)
        )
    }

    @Test
    fun replayOutcomeRequiresTheExactTargetTrack() {
        assertTrue(PaperOutcomeEvaluator.isTargetCandleObserved(22L, 22L))
        assertFalse(PaperOutcomeEvaluator.isTargetCandleObserved(22L, 23L))
        assertFalse(PaperOutcomeEvaluator.isTargetCandleObserved(0L, 22L))
    }
}
