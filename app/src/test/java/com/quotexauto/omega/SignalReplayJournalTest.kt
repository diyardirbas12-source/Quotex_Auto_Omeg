package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Test

class SignalReplayJournalTest {
    @Test
    fun replayOutcomeUsesTargetCandleDirection() {
        val target = VisualCandle(1, 10.0, 10.8, 9.9, 10.7, true)
        assertEquals("WIN", SignalReplayJournal.evaluateReplayOutcome("UP", target))
        assertEquals("LOSS", SignalReplayJournal.evaluateReplayOutcome("DOWN", target))
    }
}
