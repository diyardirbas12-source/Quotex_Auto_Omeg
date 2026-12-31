package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class AtlasStrategyCatalogueTest {
    @Test
    fun catalogueContains105UniqueIndependentEngines() {
        val options = AtlasStrategyCatalogue.all()
        assertEquals(105, AtlasStrategyCatalogue.count())
        assertEquals(105, options.size)
        assertEquals(105, options.map { it.id }.distinct().size)
        assertEquals(105, options.map { it.name }.distinct().size)
        assertEquals(100, IndependentStrategyCatalogue.count())
        assertNotNull(AtlasStrategyCatalogue.find("ALLIGATOR"))
        assertNotNull(AtlasStrategyCatalogue.find("MACD_HISTOGRAM"))
        assertNotNull(AtlasStrategyCatalogue.find("SUPERTREND"))
        assertNotNull(AtlasStrategyCatalogue.find("BOLLINGER"))
        assertNotNull(AtlasStrategyCatalogue.find("MOVING_AVERAGE"))
    }

    @Test
    fun globalReadinessRequiresFortyClosedCandlesNotFifty() {
        assertEquals(40, AtlasStrategyRouter.REQUIRED_CANDLES)
    }

    @Test
    fun allHundredCatalogueEnginesCanBeCalledIndependently() {
        val bars = risingBars(90)
        val forming = triggerAfter(bars.last())
        val base = baseDecision(bars.size)
        IndependentStrategyCatalogue.all().forEach { engine ->
            val decision = engine.evaluate(bars, forming, base)
            assertEquals(engine.name, decision.strategyName)
            assertTrue(decision.signal == "SCAN" || decision.signal == "UP" || decision.signal == "DOWN")
            assertTrue(decision.reason.isNotBlank())
            assertTrue(decision.strategyConsensus.contains(engine.name))
        }
    }

    @Test
    fun autoIsASelectionModeAndNotAnExtraStrategy() {
        assertEquals(105, AtlasStrategyCatalogue.count())
        assertEquals("AUTO", AtlasStrategyCatalogue.AUTO_ID)
        val autoTitle = AtlasStrategyCatalogue.title("AUTO")
        assertTrue(autoTitle.startsWith("AUTO ADAPTIVE"))
        assertTrue(autoTitle.contains("10"))
        assertTrue(autoTitle.contains("استراتيجيات مستقلة"))
    }

    private fun baseDecision(count: Int) = IndicatorDecision(
        signal = "SCAN",
        rsi = null,
        emaTrend = "غير محسوم",
        macdTrend = "غير مستخدم",
        reason = "اختبار المحركات المستقلة",
        closedCandles = count
    )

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

    private fun triggerAfter(last: VisualCandle): VisualCandle {
        val open = last.close
        val close = last.close + 0.12
        return VisualCandle(
            x = last.x + 1,
            open = open,
            high = max(open, close) + 0.07,
            low = min(open, close) - 0.07,
            close = close,
            bullish = true
        )
    }
}
