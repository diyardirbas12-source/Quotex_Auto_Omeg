package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoStrategySelectorTest {
    @Test
    fun alignedStrategyIsSelectedEvenWhenOtherStrategyConflictsWithM4() {
        val alligator = decision("UP", 88, M1AlligatorStrategy.STRATEGY_NAME)
        val donchian = decision("DOWN", 94, DonchianContinuation.NAME)

        val selected = TwoStrategySelector.select(alligator, donchian, m4("UP", 80))

        assertEquals("UP", selected.signal)
        assertEquals(M1AlligatorStrategy.STRATEGY_NAME, selected.strategyName)
        assertTrue(selected.strengthScore >= M1AlligatorStrategy.MIN_SCORE)
    }

    @Test
    fun noSignalIsSelectedWhenNoStrategyAgreesWithM4() {
        val alligator = decision("DOWN", 90, M1AlligatorStrategy.STRATEGY_NAME)
        val donchian = decision("SCAN", 0, DonchianContinuation.NAME)

        val selected = TwoStrategySelector.select(alligator, donchian, m4("UP", 80))

        assertEquals("SCAN", selected.signal)
    }

    @Test
    fun strongestOfAlignedStrategiesIsSelected() {
        val alligator = decision("UP", 84, M1AlligatorStrategy.STRATEGY_NAME)
        val donchian = decision("UP", 91, DonchianContinuation.NAME)

        val selected = TwoStrategySelector.select(alligator, donchian, m4("UP", 80))

        assertEquals("UP", selected.signal)
        assertEquals(DonchianContinuation.NAME, selected.strategyName)
        assertEquals(91, selected.strengthScore)
    }

    @Test
    fun weakM4ContextBlocksDirectionalSignals() {
        val alligator = decision("UP", 97, M1AlligatorStrategy.STRATEGY_NAME)
        val donchian = decision("UP", 90, DonchianContinuation.NAME)

        val selected = TwoStrategySelector.select(
            alligator, donchian, m4("UP", FourMinuteTrendEntryEngine.MIN_CONTEXT_SCORE - 1)
        )

        assertEquals("SCAN", selected.signal)
    }

    private fun decision(signal: String, score: Int, strategy: String) = IndicatorDecision(
        signal = signal,
        rsi = null,
        emaTrend = "غير محسوم",
        macdTrend = "غير محسوم",
        reason = "test",
        closedCandles = 50,
        strengthScore = score,
        strategyName = strategy
    )

    private fun m4(signal: String, score: Int) = IndicatorDecision(
        signal = signal,
        rsi = null,
        emaTrend = "غير محسوم",
        macdTrend = "غير محسوم",
        reason = "test M4",
        closedCandles = 20,
        strengthScore = score,
        overallTrend = "test M4",
        marketRegime = "test"
    )
}
