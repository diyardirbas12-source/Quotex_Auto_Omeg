package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IndependentStrategyPack50Test {
    @Test
    fun registryContainsFiftyDistinctStandaloneEngines() {
        assertEquals(50, IndependentStrategyPack50.count())
        assertEquals(50, IndependentStrategyPack50.engines.map { it.id }.distinct().size)
        assertEquals(50, IndependentStrategyPack50.names().distinct().size)
        IndependentStrategyFamily.values().forEach { family ->
            assertEquals(10, IndependentStrategyPack50.engines.count { it.family == family })
        }
    }

    @Test
    fun strategiesKeepTheirOwnNamesAndNeverRequireAnotherEngineVote() {
        val bars = (0 until 60).map { i ->
            val close = 100.0 + i * 0.02 + kotlin.math.sin(i * 0.4) * 0.005
            val open = close - 0.006
            VisualCandle(i * 20, open, close + 0.02, open - 0.02, close, true)
        }
        val last = bars.last()
        val forming = VisualCandle(
            1200, last.close, last.close + 0.04, last.close - 0.01,
            last.close + 0.035, true
        )
        val base = IndicatorDecision(
            signal = "SCAN", rsi = null, emaTrend = "غير محسوم",
            macdTrend = "غير مستخدم", reason = "", closedCandles = bars.size
        )
        IndependentStrategyPack50.engines.forEach { engine ->
            val result = engine.evaluate(bars, forming, base)
            assertEquals(engine.name, result.strategyName)
            assertTrue(result.strategyConsensus.contains(engine.name))
            assertTrue(result.signal == "SCAN" || result.signal == "UP" || result.signal == "DOWN")
        }
    }

    @Test
    fun supertrendContinuationProducesBothDirectionsAfterARealTrailRetest() {
        val engine = IndependentStrategyPack50.engineByName("Supertrend ATR Continuation")
            ?: error("Supertrend engine is missing")
        val base = IndicatorDecision(
            signal = "SCAN", rsi = null, emaTrend = "غير محسوم",
            macdTrend = "غير مستخدم", reason = "", closedCandles = 60
        )

        val rising = (0 until 54).map { i ->
            val close = 100.0 + i * 0.10
            val open = close - 0.02
            VisualCandle(i * 20, open, close + 0.06, open - 0.06, close, true)
        }.toMutableList()
        var priorClose = rising.last().close
        listOf(-0.10, -0.15, -0.10).forEach { delta ->
            val close = priorClose + delta
            rising += VisualCandle(
                x = rising.size * 20,
                open = priorClose,
                high = maxOf(priorClose, close) + 0.04,
                low = minOf(priorClose, close) - 0.04,
                close = close,
                bullish = close >= priorClose
            )
            priorClose = close
        }
        val reboundClose = priorClose + 0.18
        rising += VisualCandle(
            x = rising.size * 20,
            open = priorClose,
            high = reboundClose + 0.04,
            low = 104.78,
            close = reboundClose,
            bullish = true
        )
        priorClose = reboundClose
        repeat(2) {
            val close = priorClose + 0.12
            rising += VisualCandle(
                x = rising.size * 20,
                open = priorClose,
                high = close + 0.04,
                low = priorClose - 0.04,
                close = close,
                bullish = true
            )
            priorClose = close
        }
        val upTrigger = VisualCandle(
            x = rising.last().x + 20,
            open = priorClose,
            high = priorClose + 0.20,
            low = priorClose - 0.02,
            close = priorClose + 0.18,
            bullish = true
        )
        val up = engine.evaluate(rising, upTrigger, base)
        assertEquals("UP", up.signal)

        val falling = (0 until 54).map { i ->
            val close = 100.0 - i * 0.10
            val open = close + 0.02
            VisualCandle(i * 20, open, open + 0.06, close - 0.06, close, false)
        }.toMutableList()
        priorClose = falling.last().close
        listOf(0.10, 0.15, 0.10).forEach { delta ->
            val close = priorClose + delta
            falling += VisualCandle(
                x = falling.size * 20,
                open = priorClose,
                high = close + 0.04,
                low = minOf(priorClose, close) - 0.04,
                close = close,
                bullish = true
            )
            priorClose = close
        }
        val rejectionClose = priorClose - 0.18
        falling += VisualCandle(
            x = falling.size * 20,
            open = priorClose,
            high = 95.22,
            low = rejectionClose - 0.04,
            close = rejectionClose,
            bullish = false
        )
        priorClose = rejectionClose
        repeat(2) {
            val close = priorClose - 0.12
            falling += VisualCandle(
                x = falling.size * 20,
                open = priorClose,
                high = priorClose + 0.04,
                low = close - 0.04,
                close = close,
                bullish = false
            )
            priorClose = close
        }
        val downTrigger = VisualCandle(
            x = falling.last().x + 20,
            open = priorClose,
            high = priorClose + 0.02,
            low = priorClose - 0.20,
            close = priorClose - 0.18,
            bullish = false
        )
        val down = engine.evaluate(falling, downTrigger, base)
        assertEquals("DOWN", down.signal)
    }

    @Test
    fun supertrendRejectsPersistentTrendWithoutARetestEvenWhenTriggerIsModest() {
        val engine = IndependentStrategyPack50.engineByName("Supertrend ATR Continuation")
            ?: error("Supertrend engine is missing")
        val base = IndicatorDecision(
            signal = "SCAN", rsi = null, emaTrend = "غير محسوم",
            macdTrend = "غير مستخدم", reason = "", closedCandles = 60
        )
        val rising = (0 until 60).map { i ->
            val close = 100.0 + i * 0.10
            val open = close - 0.02
            VisualCandle(i * 20, open, close + 0.06, open - 0.06, close, true)
        }
        val last = rising.last()
        val modestUp = VisualCandle(
            1200, last.close, last.close + 0.20,
            last.close - 0.20, last.close + 0.05, true
        )
        val up = engine.evaluate(rising, modestUp, base)
        assertEquals("SCAN", up.signal)

        val falling = (0 until 60).map { i ->
            val close = 100.0 - i * 0.10
            val open = close + 0.02
            VisualCandle(i * 20, open, open + 0.06, close - 0.06, close, false)
        }
        val downLast = falling.last()
        val modestDown = VisualCandle(
            1200, downLast.close, downLast.close + 0.20,
            downLast.close - 0.20, downLast.close - 0.05, false
        )
        val down = engine.evaluate(falling, modestDown, base)
        assertEquals("SCAN", down.signal)
    }

    @Test
    fun dispatchReturnsAtMostOneEngineForTheRequestedFamily() {
        val bars = (0 until 60).map { i ->
            val close = 100.0 + i * 0.08
            val open = close - 0.02
            VisualCandle(i * 20, open, close + 0.04, open - 0.04, close, true)
        }
        val selected = IndependentStrategyPack50.select(IndependentStrategyFamily.TREND, bars, null)
        assertTrue(selected == null || selected.family == IndependentStrategyFamily.TREND)
        assertNotEquals(
            IndependentStrategyFamily.RANGE,
            selected?.family
        )
    }
}