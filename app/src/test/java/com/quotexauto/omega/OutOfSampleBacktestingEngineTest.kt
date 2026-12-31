package com.quotexauto.omega

import org.junit.Assert.*
import org.junit.Test

class OutOfSampleBacktestingEngineTest {
    @Test
    fun splitIsChronologicalAndNonOverlapping() {
        val trades = sampleTrades(20)
        val split = OutOfSampleBacktestingEngine.splitChronologically(trades)
        assertEquals(12, split.training.size)
        assertEquals(4, split.calibration.size)
        assertEquals(4, split.outOfSampleTest.size)
        assertTrue(split.training.last().timestampMillis < split.calibration.first().timestampMillis)
        assertTrue(split.calibration.last().timestampMillis < split.outOfSampleTest.first().timestampMillis)
    }

    @Test
    fun reportsWinRateExpectedValueAndLosingStreak() {
        val trades = listOf(
            trade(0, true), trade(1, true), trade(2, false), trade(3, false),
            trade(4, false), trade(5, true), trade(6, true), trade(7, false),
            trade(8, true), trade(9, true)
        )
        val metrics = OutOfSampleBacktestingEngine.evaluate(trades)
        assertEquals(10, metrics.totalSignals)
        assertEquals(6, metrics.winningSignals)
        assertEquals(4, metrics.losingSignals)
        assertEquals(60.0, metrics.winRatePercent!!, 0.0001)
        assertEquals(0.08, metrics.expectedValuePerStake!!, 0.0001)
        assertEquals(3, metrics.maximumLosingStreak)
    }

    @Test
    fun onlyPublishesReportWhenTheOutOfSamplePartitionHasAtLeastFiftySignals() {
        val belowThreshold = sampleTrades(245)
        val atThreshold = sampleTrades(246)

        assertNull(
            IndependentStrategyBacktestingEngine.outOfSampleReportIfReady(belowThreshold)
        )
        val report = IndependentStrategyBacktestingEngine
            .outOfSampleReportIfReady(atThreshold)

        assertNotNull(report)
        assertEquals(
            IndependentStrategyBacktestingEngine.MIN_OOS_SIGNALS,
            report!!.outOfSampleMetrics.totalSignals
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesUnsortedChronologyInsteadOfSilentlySorting() {
        OutOfSampleBacktestingEngine.splitChronologically(listOf(trade(2, true), trade(1, false)))
    }

    private fun sampleTrades(count: Int) = (0 until count).map { trade(it, it % 3 != 0) }
    private fun trade(i: Int, won: Boolean) = BacktestTrade(
        timestampMillis = i * 60_000L,
        strategy = if (i % 2 == 0) "Bollinger" else "Moving Average",
        marketRegime = if (i % 2 == 0) "SIDEWAYS" else "TREND",
        won = won,
        payoutRatio = 0.80
    )
}
