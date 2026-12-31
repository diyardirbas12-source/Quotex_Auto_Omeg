package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Atlas105StrategyBacktestingEngineTest {
    @Test
    fun labProducesOneIndependentRowForEveryCatalogueEngine() {
        val bars = (0 until 150).map { index ->
            val base = 1.0800 + index * 0.00012 + kotlin.math.sin(index * 0.73) * 0.00035
            val open = base - kotlin.math.sin(index * 0.91) * 0.00012
            val close = base + kotlin.math.sin(index * 1.17) * 0.00018
            OhlcBar(
                timestampMillis = 1_700_000_000_000L + index * 60_000L,
                open = open,
                high = maxOf(open, close) + 0.00018,
                low = minOf(open, close) - 0.00018,
                close = close
            )
        }
        val report = IndependentStrategyBacktestingEngine.evaluate(
            OhlcHistory("EURUSD", "M1", bars),
            payoutRatio = 0.80
        )

        assertEquals(105, AtlasStrategyCatalogue.count())
        assertEquals(105, report.enginesTested)
        assertEquals(105, report.rows.map { it.strategyId }.distinct().size)
        assertEquals(105, report.rows.map { it.strategyName }.distinct().size)
        assertTrue(report.testedTargetCandles > 0)
        assertTrue(report.rows.any { it.strategyId == "ALLIGATOR" })
        assertTrue(report.rows.any { it.strategyId == "MACD_HISTOGRAM" })
        assertTrue(report.rows.any { it.strategyId == "SUPERTREND" })
        assertTrue(report.rows.any { it.strategyId == "BOLLINGER" })
        assertTrue(report.rows.any { it.strategyId == "MOVING_AVERAGE" })
    }
}
