package com.quotexauto.omega

import org.junit.Assert.*
import org.junit.Test

class OutOfSampleBacktestingEngineTest {
    @Test fun splitIsChronologicalAndNonOverlapping() {
        val split=OutOfSampleBacktestingEngine.splitChronologically(sampleTrades(20))
        assertEquals(12,split.training.size); assertEquals(4,split.calibration.size); assertEquals(4,split.outOfSampleTest.size)
        assertTrue(split.training.last().timestampMillis<split.calibration.first().timestampMillis)
        assertTrue(split.calibration.last().timestampMillis<split.outOfSampleTest.first().timestampMillis)
    }
    @Test fun reportsWinRateExpectedValueAndLosingStreak() {
        val trades=listOf(trade(0,true),trade(1,true),trade(2,false),trade(3,false),trade(4,false),trade(5,true),trade(6,true),trade(7,false),trade(8,true),trade(9,true))
        val m=OutOfSampleBacktestingEngine.evaluate(trades)
        assertEquals(10,m.totalSignals); assertEquals(6,m.winningSignals); assertEquals(4,m.losingSignals)
        assertEquals(60.0,m.winRatePercent!!,0.0001); assertEquals(0.08,m.expectedValuePerStake!!,0.0001)
        assertEquals(3,m.maximumLosingStreak)
    }
    @Test fun rollingFoldsAreDisjointAndTrainingWindowExpands() {
        val result=OutOfSampleBacktestingEngine.rollingWalkForward(sampleTrades(170))
        assertEquals(3,result.folds.size); assertEquals(51,result.outOfSampleMetrics!!.totalSignals)
        assertTrue(result.folds.zipWithNext().all { it.first.testEndMillis<it.second.testStartMillis })
        assertTrue(result.folds.zipWithNext().all { it.first.trainingSamples<it.second.trainingSamples })
    }
    @Test fun refusesToPublishAnUnderSampledRollingReport() {
        assertNull(IndependentStrategyBacktestingEngine.outOfSampleReportIfReady(sampleTrades(169)))
        val report=IndependentStrategyBacktestingEngine.outOfSampleReportIfReady(sampleTrades(170))
        assertNotNull(report); assertEquals(3,report!!.rollingFolds.size)
        assertEquals(51,report.rollingOutOfSampleMetrics!!.totalSignals)
    }
    @Test(expected=IllegalArgumentException::class)
    fun refusesUnsortedChronologyInsteadOfSilentlySorting() {
        OutOfSampleBacktestingEngine.splitChronologically(listOf(trade(2,true),trade(1,false)))
    }
    private fun sampleTrades(n:Int)=(0 until n).map { trade(it,it%3!=0) }
    private fun trade(i:Int,won:Boolean)=BacktestTrade(i*60_000L,if(i%2==0)"Bollinger" else "Moving Average",if(i%2==0)"SIDEWAYS" else "TREND",won,0.80)
}
