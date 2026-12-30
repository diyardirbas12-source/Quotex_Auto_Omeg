package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class M1AlligatorStrategyTest {
    @Test
    fun requiresFiftyClosedMinuteCandles() {
        val result = M1AlligatorStrategy.evaluate(risingBars(49))
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("49/50"))
    }

    @Test
    fun rejectsMalformedOhlcInsteadOfGuessing() {
        val bars = risingBars(50).toMutableList()
        bars[30] = bars[30].copy(high = bars[30].low)
        val result = M1AlligatorStrategy.evaluate(bars)
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("OHLC"))
    }

    @Test
    fun sidewaysMarketDoesNotReceiveDirectionalSignal() {
        val bars = (0 until 50).map { index ->
            VisualCandle(index, 50.0, 50.08, 49.92, 50.0, false)
        }
        val result = M1AlligatorStrategy.evaluate(bars)
        assertEquals("SCAN", result.signal)
        assertEquals(0, result.strengthScore)
    }

    @Test
    fun confirmsBearishAlligatorAoPullbackAndBreakoutAcrossFiftyCandles() {
        val result = M1AlligatorStrategy.evaluate(bearishSetup())
        assertEquals("DOWN", result.signal)
        assertTrue(result.strengthScore >= M1AlligatorStrategy.MIN_SCORE)
        assertTrue(result.reason.contains("50 شمعة M1"))
    }

    @Test
    fun rejectsInvalidFormingCandleBeforeEntry() {
        val invalid = VisualCandle(
            x = 99, open = 97.0, high = 96.0, low = 95.0,
            close = 96.5, bullish = false
        )
        val result = M1AlligatorStrategy.evaluate(
            visibleClosedCandles = bearishSetup(),
            formingCandle = invalid
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("الشمعة الجارية"))
    }

    @Test
    fun alligatorExportsDirectionalEvidenceForOutcomeLearning() {
        val result = M1AlligatorStrategy.evaluate(bearishSetup())
        assertEquals("DOWN", result.signal)
        assertTrue(kotlin.math.abs(result.trendFeature) > 0.0)
        assertTrue(kotlin.math.abs(result.momentumFeature) > 0.0)
        assertTrue(kotlin.math.abs(result.priceActionFeature) > 0.0)
        assertTrue(kotlin.math.abs(result.secondaryFeature) > 0.0)
    }

    @Test
    fun strategyDoesNotRequireASpecificAssetParameter() {
        assertEquals("Alligator Trend Continuation", M1AlligatorStrategy.STRATEGY_NAME)
        assertEquals(50, M1AlligatorStrategy.REQUIRED_CANDLES)
        assertEquals(70, M1AlligatorStrategy.MIN_SCORE)
    }

    private fun risingBars(size: Int): List<VisualCandle> =
        (0 until size).map { index ->
            val close = 50.0 + index * 0.05
            val open = if (index == 0) close - 0.02 else 50.0 + (index - 1) * 0.05
            VisualCandle(index, open, max(open, close) + 0.08, min(open, close) - 0.08, close, close >= open)
        }

    private fun bearishSetup(): List<VisualCandle> {
        val closes = listOf(
            99.95853, 100.09017, 100.10782, 99.97572, 99.68885,
            99.40063, 99.30627, 99.32307, 99.38402, 99.43751,
            99.42253, 99.39524, 99.16197, 98.87637, 98.68736,
            98.62862, 98.71046, 98.76520, 98.81649, 98.73211,
            98.59795, 98.35580, 98.01712, 97.94410, 97.99025,
            98.10575, 98.13501, 98.12553, 97.95475, 97.74873,
            97.49565, 97.27642, 97.36637, 97.41397, 97.47619,
            97.52153, 97.38526, 97.13700, 96.94017, 96.79037,
            96.64704, 96.74445, 96.77570, 96.93280, 96.86694,
            96.77469, 96.80109, 96.92147, 97.07002, 96.64504
        )
        return closes.mapIndexed { index, close ->
            val open = if (index == 0) close + 0.03 else closes[index - 1]
            VisualCandle(
                x = index,
                open = open,
                high = max(open, close) + 0.10,
                low = min(open, close) - 0.10,
                close = close,
                bullish = close >= open
            )
        }
    }
}
