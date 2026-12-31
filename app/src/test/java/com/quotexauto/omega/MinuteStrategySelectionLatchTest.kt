package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class MinuteStrategySelectionLatchTest {
    @Test
    fun locksOneStableStrategyForTheWholeM1Interval() {
        val latch = MinuteStrategySelectionLatch(requiredStableReads = 3)
        val trend = trendBars()
        val range = rangeBars()

        val first = latch.observe(100L, trend)
        val second = latch.observe(100L, trend)
        val third = latch.observe(100L, trend)

        val firstSelection = first ?: error("First regime read was not classified")
        val secondSelection = second ?: error("Second regime read was not classified")
        val thirdSelection = third ?: error("Third regime read was not classified")
        assertTrue(!firstSelection.locked)
        assertTrue(!secondSelection.locked)
        assertTrue(thirdSelection.locked)
        assertEquals(IndependentMarketRegime.TREND, thirdSelection.state.regime)

        // Even if a later visual frame temporarily classifies as RANGE, the
        // engine selected for this minute cannot switch.
        val duringSameMinute = latch.observe(100L, range)
            ?: error("Locked selection disappeared inside the same minute")
        assertEquals(IndependentMarketRegime.TREND, duringSameMinute.state.regime)
        assertEquals(thirdSelection.state.strategyName, duringSameMinute.state.strategyName)
        assertTrue(duringSameMinute.locked)
    }

    @Test
    fun regimeChangeMustPersistAcrossTwoConsecutiveM1Intervals() {
        val latch = MinuteStrategySelectionLatch(requiredStableReads = 2)
        val trend = trendBars()
        val range = rangeBars()

        latch.observe(200L, trend)
        val lockedTrend = latch.observe(200L, trend)!!
        assertTrue(lockedTrend.locked)
        assertEquals(IndependentMarketRegime.TREND, lockedTrend.state.regime)

        // One new M1 classification is not enough to rotate the engine.
        val firstRangeInterval = latch.observe(201L, range)!!
        assertTrue(firstRangeInterval.locked)
        assertEquals(IndependentMarketRegime.TREND, firstRangeInterval.state.regime)
        assertEquals(lockedTrend.state.strategyName, firstRangeInterval.state.strategyName)

        // The same new regime in the next consecutive M1 interval is confirmed.
        val secondRangeInterval = latch.observe(202L, range)!!
        assertTrue(secondRangeInterval.locked)
        assertEquals(IndependentMarketRegime.RANGE, secondRangeInterval.state.regime)
    }

    @Test
    fun sameRegimeEngineChangeIsStabilizedWithinOneM1Interval() {
        val latch = MinuteStrategySelectionLatch(requiredStableReads = 3)
        val firstEngine = state(IndependentMarketRegime.TREND, "Trend engine A")
        val replacementEngine = state(IndependentMarketRegime.TREND, "Trend engine B")

        latch.observeClassified(500L, firstEngine)
        latch.observeClassified(500L, firstEngine)
        val initialLock = latch.observeClassified(500L, firstEngine)!!
        assertTrue(initialLock.locked)
        assertEquals("Trend engine A", initialLock.state.strategyName)

        val firstRead = latch.observeClassified(501L, replacementEngine)!!
        val secondRead = latch.observeClassified(501L, replacementEngine)!!
        val thirdRead = latch.observeClassified(501L, replacementEngine)!!

        assertTrue(!firstRead.locked)
        assertTrue(!secondRead.locked)
        assertTrue(thirdRead.locked)
        assertEquals(IndependentMarketRegime.TREND, thirdRead.state.regime)
        assertEquals("Trend engine B", thirdRead.state.strategyName)
        assertEquals(3, thirdRead.stableReads)
    }

    @Test
    fun regimeChangeConfirmationDoesNotDependOnEngineNameStayingIdentical() {
        val latch = MinuteStrategySelectionLatch(
            requiredStableReads = 2,
            requiredRegimeChangeIntervals = 2
        )
        val trend = state(IndependentMarketRegime.TREND, "Trend engine A")
        val rangeEngineA = state(IndependentMarketRegime.RANGE, "Range engine A")
        val rangeEngineB = state(IndependentMarketRegime.RANGE, "Range engine B")

        latch.observeClassified(600L, trend)
        val committedTrend = latch.observeClassified(600L, trend)!!
        assertTrue(committedTrend.locked)

        val firstRangeInterval = latch.observeClassified(601L, rangeEngineA)!!
        assertEquals(IndependentMarketRegime.TREND, firstRangeInterval.state.regime)
        assertTrue(firstRangeInterval.locked)

        // The regime remains RANGE on the next minute even though its selected
        // specialist changes. That must still count as the second regime reading.
        val secondRangeInterval = latch.observeClassified(602L, rangeEngineB)!!
        assertEquals(IndependentMarketRegime.RANGE, secondRangeInterval.state.regime)
        assertEquals("Range engine B", secondRangeInterval.state.strategyName)
        assertTrue(secondRangeInterval.locked)
    }

    @Test
    fun incompleteHistoryCannotLockASelection() {
        val latch = MinuteStrategySelectionLatch(requiredStableReads = 2)
        val short = trendBars().take(20)
        val selection = latch.observe(300L, short)
        assertTrue(selection == null || !selection.locked)
    }

    @Test
    fun insufficientDataNeverReusesACommittedSelectionFromThePreviousMinute() {
        val latch = MinuteStrategySelectionLatch(requiredStableReads = 2)
        val trend = state(IndependentMarketRegime.TREND, "Trend engine A")
        val insufficient = MarketStrategyState(
            regime = IndependentMarketRegime.INSUFFICIENT_DATA,
            strategyName = null,
            efficiencyRatio = 0.0,
            displacementAtr = 0.0,
            volatilityRatio = 0.0
        )

        latch.observeClassified(700L, trend)
        val committed = latch.observeClassified(700L, trend)
            ?: error("Initial trend selection was not produced")
        assertTrue(committed.locked)

        val invalidNextMinute = latch.observeClassified(701L, insufficient)
            ?: error("Insufficient-data state should remain visible to the caller")
        assertEquals(IndependentMarketRegime.INSUFFICIENT_DATA, invalidNextMinute.state.regime)
        assertEquals(null, invalidNextMinute.state.strategyName)
        assertTrue(!invalidNextMinute.locked)
        assertEquals(null, latch.current())
    }

    @Test
    fun insufficientFrameInvalidatesALockInsideTheSameMinute() {
        val latch = MinuteStrategySelectionLatch(requiredStableReads = 2)
        val trend = state(IndependentMarketRegime.TREND, "Trend engine A")
        val insufficient = MarketStrategyState(
            regime = IndependentMarketRegime.INSUFFICIENT_DATA,
            strategyName = null,
            efficiencyRatio = 0.0,
            displacementAtr = 0.0,
            volatilityRatio = 0.0
        )

        latch.observeClassified(800L, trend)
        val committed = latch.observeClassified(800L, trend)
            ?: error("Initial trend selection was not produced")
        assertTrue(committed.locked)

        val invalidSameMinute = latch.observeClassified(800L, insufficient)
            ?: error("Insufficient-data state should be returned")
        assertEquals(IndependentMarketRegime.INSUFFICIENT_DATA, invalidSameMinute.state.regime)
        assertTrue(!invalidSameMinute.locked)
        assertEquals(null, latch.current())
    }

    @Test
    fun recoveredValidFrameMustRebuildStabilityBeforeRelockingPreviousEngine() {
        val latch = MinuteStrategySelectionLatch(requiredStableReads = 2)
        val trend = state(IndependentMarketRegime.TREND, "Trend engine A")
        val insufficient = MarketStrategyState(
            regime = IndependentMarketRegime.INSUFFICIENT_DATA,
            strategyName = null,
            efficiencyRatio = 0.0,
            displacementAtr = 0.0,
            volatilityRatio = 0.0
        )

        latch.observeClassified(900L, trend)
        val initialLock = latch.observeClassified(900L, trend)
            ?: error("Initial strategy selection was not produced")
        assertTrue(initialLock.locked)

        latch.observeClassified(901L, insufficient)
        val firstRecoveredRead = latch.observeClassified(901L, trend)
            ?: error("Recovered strategy classification was not produced")
        assertTrue(!firstRecoveredRead.locked)
        assertEquals(1, firstRecoveredRead.stableReads)
        assertEquals("Trend engine A", firstRecoveredRead.state.strategyName)

        val secondRecoveredRead = latch.observeClassified(901L, trend)
            ?: error("Second recovered strategy classification was not produced")
        assertTrue(secondRecoveredRead.locked)
        assertEquals(2, secondRecoveredRead.stableReads)
    }

    @Test
    fun resetClearsCommittedEngineBeforeSwitchingTheChartPair() {
        val latch = MinuteStrategySelectionLatch(requiredStableReads = 2)
        val trend = trendBars()
        val range = rangeBars()

        latch.observe(400L, trend)
        val committed = latch.observe(400L, trend)
            ?: error("Initial trend selection was not produced")
        assertTrue(committed.locked)
        assertEquals(IndependentMarketRegime.TREND, committed.state.regime)

        latch.reset()
        val firstNewChartRead = latch.observe(400L, range)
            ?: error("New chart regime was not classified")
        assertTrue(!firstNewChartRead.locked)
        assertEquals(IndependentMarketRegime.RANGE, firstNewChartRead.state.regime)
    }

    private fun state(
        regime: IndependentMarketRegime,
        strategyName: String
    ) = MarketStrategyState(
        regime = regime,
        strategyName = strategyName,
        efficiencyRatio = 0.55,
        displacementAtr = 1.10,
        volatilityRatio = 1.0
    )

    private fun trendBars(): List<VisualCandle> = (0 until 60).map { i ->
        val close = 100.0 + i * 0.10
        val open = close - 0.04
        VisualCandle(i * 20, open, close + 0.08, open - 0.08, close, true)
    }

    private fun rangeBars(): List<VisualCandle> = (0 until 60).map { i ->
        val close = 100.0 + sin(i * 0.8) * 0.04
        val open = 100.0 + sin((i - 1) * 0.8) * 0.04
        VisualCandle(
            i * 20, open, max(open, close) + 0.07, min(open, close) - 0.07,
            close, close >= open
        )
    }
}
