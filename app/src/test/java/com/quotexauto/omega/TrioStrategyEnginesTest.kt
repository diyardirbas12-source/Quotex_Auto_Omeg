package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class TrioStrategyEnginesTest {
    private val base = IndicatorDecision(
        signal = "SCAN",
        rsi = null,
        emaTrend = "غير محسوم",
        macdTrend = "غير مستخدم",
        reason = "اختبار المحركات المستقلة",
        closedCandles = 60
    )

    @Test
    fun routerInvokesOnlyTheSelectedEngineAndKeepsItsOwnIdentity() {
        val bars = risingBars(70)
        val forming = triggerAfter(bars.last(), bullish = true)
        val engines = TrioStrategyEngine.values()
        val decisions = engines.map { TrioStrategyRouter.evaluate(it, bars, forming, base) }

        assertEquals(3, decisions.size)
        assertEquals(
            engines.map { it.title }.toSet(),
            decisions.map { it.strategyName }.toSet()
        )
        decisions.forEachIndexed { index, decision ->
            assertTrue(decision.signal == "SCAN" || decision.signal == "UP" || decision.signal == "DOWN")
            assertTrue(decision.reason.isNotBlank())
            assertTrue(decision.strategyConsensus.contains(engines[index].title))
        }
        assertFalse(decisions.any { it.strategyConsensus.contains("لا تصويت") && it.signal == "UP" && it.signal == "DOWN" })
    }

    @Test
    fun macdHistogramUsesItsOwnLineSignalAndHistogramValues() {
        val bars = acceleratingBars(70)
        val forming = triggerAfter(bars.last(), bullish = true)
        val result = MacdHistogramIndependentStrategy.evaluate(bars, forming, base)

        assertEquals(MacdHistogramIndependentStrategy.NAME, result.strategyName)
        assertEquals("UP", result.signal)
        assertTrue(result.strengthScore >= TrioStrategyRouter.MIN_FINAL_SCORE)
        assertTrue(result.macdLine == null || result.macdLine!!.isFinite())
        assertTrue(result.macdSignal == null || result.macdSignal!!.isFinite())
        assertTrue(result.macdHistogram == null || result.macdHistogram!!.isFinite())
        assertTrue(result.strategyConsensus.contains("لا يدخل Alligator"))
        assertTrue(result.strategyConsensus.contains("لا يدخل Supertrend"))
    }

    @Test
    fun macdHistogramNeverProducesAnEntryWithoutAValidFormingCandle() {
        val bars = acceleratingBars(70)
        val result = MacdHistogramIndependentStrategy.evaluate(bars, null, base)
        assertEquals("SCAN", result.signal)
        assertEquals(MacdHistogramIndependentStrategy.NAME, result.strategyName)
    }

    @Test
    fun supertrendSeriesIsFiniteAndFollowsAStableUptrend() {
        val bars = risingBars(70)
        val points = SupertrendIndependentStrategy.calculateSeries(bars)
        assertEquals(bars.size, points.size)
        assertTrue(points.all { it.line.isFinite() && it.atr.isFinite() && it.atr > 0.0 })
        assertTrue(points.last().bullish)
    }

    @Test
    fun supertrendDoesNotChaseAContinuousTrendWithoutARetest() {
        val bars = risingBars(70)
        val forming = triggerAfter(bars.last(), bullish = true)
        val result = SupertrendIndependentStrategy.evaluate(bars, forming, base)
        assertEquals("SCAN", result.signal)
        assertEquals(SupertrendIndependentStrategy.NAME, result.strategyName)
        assertTrue(result.reason.contains("ملامسة فعلية"))
    }

    @Test
    fun supertrendAcceptsOnlyARealTrailRetestFollowedByResumption() {
        val bars = risingBars(55).toMutableList()
        val beforeRetest = SupertrendIndependentStrategy.calculateSeries(bars).last()
        val atr = beforeRetest.atr
        val low = beforeRetest.line - atr * 0.05
        val open = beforeRetest.line + atr * 0.07
        val close = beforeRetest.line + atr * 0.25
        bars += VisualCandle(
            x = bars.last().x + 1,
            open = open,
            high = close + atr * 0.08,
            low = low,
            close = close,
            bullish = true
        )
        var prior = close
        repeat(2) {
            val next = prior + atr * 0.14
            bars += VisualCandle(
                x = bars.last().x + 1,
                open = prior,
                high = next + atr * 0.08,
                low = prior - atr * 0.03,
                close = next,
                bullish = true
            )
            prior = next
        }
        val forming = VisualCandle(
            x = bars.last().x + 1,
            open = prior,
            high = prior + atr * 0.25,
            low = prior - atr * 0.04,
            close = prior + atr * 0.20,
            bullish = true
        )
        val result = SupertrendIndependentStrategy.evaluate(bars, forming, base)
        assertEquals(SupertrendIndependentStrategy.NAME, result.strategyName)
        assertEquals("Expected a valid Supertrend retest entry: ${result.reason}", "UP", result.signal)
        assertTrue(result.strengthScore >= TrioStrategyRouter.MIN_FINAL_SCORE)
    }

    @Test
    fun alligatorRemainsAStandaloneEngineWithNoMacdOrSupertrendConfirmation() {
        val bars = risingBars(70)
        val forming = triggerAfter(bars.last(), bullish = true)
        val result = M1AlligatorStrategy.evaluate(
            visibleClosedCandles = bars,
            diagnosticBase = base,
            formingCandle = forming,
            minimumScore = 65
        )
        assertEquals(M1AlligatorStrategy.STRATEGY_NAME, result.strategyName)
        assertFalse(result.strategyConsensus.contains("MACD Histogram"))
        assertFalse(result.strategyConsensus.contains("Supertrend"))
    }

    @Test
    fun paperJournalTracksEveryStandaloneEngineSeparately() {
        assertTrue(PaperSignalJournal.isTrackedStrategy(M1AlligatorStrategy.STRATEGY_NAME))
        assertTrue(PaperSignalJournal.isTrackedStrategy(TrioStrategyEngine.ALLIGATOR.title))
        assertTrue(PaperSignalJournal.isTrackedStrategy(MacdHistogramIndependentStrategy.NAME))
        assertTrue(PaperSignalJournal.isTrackedStrategy(SupertrendIndependentStrategy.NAME))
    }

    @Test
    fun invalidOhlcIsRejectedBeforeEveryEngineCalculatesIndicators() {
        val bars = risingBars(60).toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = last.copy(high = last.close - 1.0)
        TrioStrategyEngine.values().forEach { engine ->
            val result = TrioStrategyRouter.evaluate(engine, bars, null, base)
            assertEquals("SCAN", result.signal)
            assertTrue(result.reason.contains("غير صالحة"))
        }
    }

    private fun risingBars(count: Int): List<VisualCandle> = (0 until count).map { i ->
        val close = 100.0 + i * 0.035 + sin(i * 0.42) * 0.025
        val open = close - 0.035
        VisualCandle(
            x = i,
            open = open,
            high = max(open, close) + 0.075,
            low = min(open, close) - 0.075,
            close = close,
            bullish = close >= open
        )
    }

    private fun acceleratingBars(count: Int): List<VisualCandle> = (0 until count).map { i ->
        val step = if (i < count - 6) 0.025 else 0.085
        val close = 100.0 + i * 0.025 + max(0, i - (count - 6)) * (step - 0.025)
        val open = close - step * 0.70
        VisualCandle(
            x = i,
            open = open,
            high = close + 0.20,
            low = open - 0.20,
            close = close,
            bullish = true
        )
    }

    private fun triggerAfter(last: VisualCandle, bullish: Boolean): VisualCandle {
        val open = last.close
        val close = if (bullish) last.close + 0.12 else last.close - 0.12
        return VisualCandle(
            x = last.x + 1,
            open = open,
            high = max(open, close) + 0.07,
            low = min(open, close) - 0.07,
            close = close,
            bullish = bullish
        )
    }
}
