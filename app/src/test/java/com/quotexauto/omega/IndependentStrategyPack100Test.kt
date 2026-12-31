package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class IndependentStrategyPack100Test {
    @Test
    fun catalogueHasOneHundredDistinctIndependentStrategies() {
        val engines = IndependentStrategyCatalogue.all()
        assertEquals(100, engines.size)
        assertEquals(100, engines.map { it.id }.distinct().size)
        assertEquals(100, engines.map { it.name }.distinct().size)
        IndependentStrategyFamily.values().forEach { family ->
            assertEquals(20, engines.count { it.family == family })
        }
        assertEquals(100, IndependentStrategyCatalogue.names().distinct().size)
    }

    @Test
    fun everyEngineCanEvaluateClosedHistoryWithoutThrowingOrBorrowingAnotherName() {
        val base = IndicatorDecision(
            signal = "SCAN",
            rsi = null,
            emaTrend = "غير محسوم",
            macdTrend = "غير مستخدم",
            reason = "اختبار",
            closedCandles = 80
        )
        val scenarios = listOf(
            makeBars(rising = true),
            makeBars(rising = false),
            makeBars(rising = true, choppy = true)
        )
        IndependentStrategyCatalogue.all().forEach { engine ->
            scenarios.forEach { closed ->
                val last = closed.last()
                val forming = VisualCandle(
                    x = last.x + 20,
                    open = last.close,
                    high = last.close + 0.11,
                    low = last.close - 0.03,
                    close = last.close + 0.08,
                    bullish = true
                )
                val result = engine.evaluate(closed, forming, base)
                assertEquals(engine.name, result.strategyName)
                assertTrue(result.signal == "SCAN" || result.signal == "UP" || result.signal == "DOWN")
                assertTrue(result.strengthScore in 0..100)
                assertTrue(result.reason.isNotBlank())
            }
        }
    }

    @Test
    fun autoCanQualifyAnIndependentSetupFromTheFullClosedHistoryWithoutAnExtraTriggerBar() {
        val bars = makeBars(rising = true)
        val engine = IndependentStrategyCatalogue.byId("T06")
            ?: throw AssertionError("Parabolic SAR independent engine is missing")
        val eligible = IndependentStrategyPack100.qualifiedCandidates(
            family = IndependentStrategyFamily.TREND,
            bars = bars,
            honorEnablement = false
        )
        assertTrue(eligible.any { it.id == engine.id })
        val decision = engine.evaluateClosedSetup(
            bars,
            IndicatorEngine.waitDecision("اختبار إعداد مغلق", bars.size)
        )
        assertEquals("UP", decision.signal)
        assertEquals(bars.size, decision.closedCandles)
    }

    @Test
    fun closedCandleBacktestTestsAllEnginesWithoutReadingTheTargetCandle() {
        val history = OhlcHistory(
            asset = "EURUSD",
            timeframe = "M1",
            bars = (0 until 80).map { i ->
                val close = 1.1000 + i * 0.00005 + sin(i * 0.61) * 0.00010
                val open = close - 0.00004
                OhlcBar(
                    timestampMillis = i * 60_000L,
                    open = open,
                    high = maxOf(open, close) + 0.00003,
                    low = minOf(open, close) - 0.00003,
                    close = close
                )
            }
        )
        val original = IndependentStrategyBacktestingEngine.evaluate(history, payoutRatio = 0.80)
        val last = history.bars.last()
        val reversedTargetClose = last.open - 0.00020
        val changedTarget = last.copy(
            close = reversedTargetClose,
            high = last.open + 0.00003,
            low = reversedTargetClose - 0.00003
        )
        val changedHistory = history.copy(bars = history.bars.dropLast(1) + changedTarget)
        val changed = IndependentStrategyBacktestingEngine.evaluate(changedHistory, payoutRatio = 0.80)

        assertEquals(105, original.enginesTested)
        assertEquals(105, changed.enginesTested)
        assertEquals(39, original.testedTargetCandles)
        assertEquals(
            original.rows.map { Triple(it.strategyId, it.setupSamples, it.eligibleTargets) },
            changed.rows.map { Triple(it.strategyId, it.setupSamples, it.eligibleTargets) }
        )
        assertTrue(original.rows.all { it.outOfSampleReport == null })
        assertTrue(changed.rows.all { it.outOfSampleReport == null })
    }

    private fun makeBars(rising: Boolean, choppy: Boolean = false): List<VisualCandle> =
        (0 until 80).map { i ->
            val direction = if (rising) 1.0 else -1.0
            val wave = sin(i * 0.61) * if (choppy) 0.18 else 0.045
            val close = 100.0 + direction * i * 0.065 + wave
            val open = close - direction * (0.025 + absWave(i) * 0.015)
            val high = maxOf(open, close) + 0.065
            val low = minOf(open, close) - 0.065
            VisualCandle(
                x = i * 20,
                open = open,
                high = high,
                low = low,
                close = close,
                bullish = close >= open
            )
        }

    private fun absWave(index: Int): Double = kotlin.math.abs(sin(index * 0.33))
}
