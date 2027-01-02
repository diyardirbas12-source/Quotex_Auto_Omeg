package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin
import kotlin.math.sqrt

class ExpandedEntryPatternTest {
    private fun rising(count: Int = 90, slope: Double = 0.10): MutableList<AlligatorCandle> =
        (0 until count).map { i ->
            val close = 100.0 + i * slope + sin(i * 0.7) * 0.12
            val open = close - 0.15
            AlligatorCandle(open, close + 0.25, close - 0.25, close)
        }.toMutableList()

    private fun range(count: Int = 70): MutableList<AlligatorCandle> =
        (0 until count).map { i ->
            val close = 100.0 + sin(i * 0.9) * 0.35
            val open = close + if (i % 2 == 0) -0.04 else 0.04
            AlligatorCandle(open, maxOf(open, close) + 0.10, minOf(open, close) - 0.10, close)
        }.toMutableList()

    private fun tight(count: Int = 70): MutableList<AlligatorCandle> =
        (0 until count).map { i ->
            val close = 100.0 + ((i % 3) - 1) * 0.01
            val open = close + if (i % 2 == 0) -0.02 else 0.02
            AlligatorCandle(open, maxOf(open, close) + 0.04, minOf(open, close) - 0.04, close)
        }.toMutableList()

    private fun ema(values: List<Double>, period: Int): DoubleArray {
        val out = DoubleArray(values.size)
        val alpha = 2.0 / (period + 1.0)
        var current = values.take(period).average()
        for (i in 0 until period) out[i] = current
        for (i in period until values.size) {
            current = values[i] * alpha + current * (1.0 - alpha)
            out[i] = current
        }
        return out
    }

    private fun bands(candles: List<AlligatorCandle>, end: Int): Triple<Double, Double, Double> {
        val values = (end - 19..end).map { candles[it].close }
        val middle = values.average()
        val sd = sqrt(values.map { (it - middle) * (it - middle) }.average())
        return Triple(middle, middle + 2.0 * sd, middle - 2.0 * sd)
    }

    @Test
    fun alligatorAwakeningRuleIsTestedInIsolation() {
        assertTrue(AlligatorEngine.isAwakening(0.20, 0.42, 0.22, true, true, true))
        assertEquals(false, AlligatorEngine.isAwakening(0.42, 0.50, 0.08, true, true, true))
    }

    @Test
    fun alligatorTeethPullbackRuleIsTestedInIsolation() {
        assertTrue(AlligatorEngine.isTeethPullback(
            true, 100.0, 102.0, 101.2, 101.0, 1.0, true, true, true
        ))
        assertTrue(AlligatorEngine.isTeethPullback(
            false, 98.0, 102.0, 99.0, 100.0, 1.0, true, true, true
        ))
        assertEquals(false, AlligatorEngine.isTeethPullback(
            true, 101.5, 102.0, 101.8, 101.0, 1.0, true, true, true
        ))
    }

    @Test
    fun alligatorMouthReentryRuleIsTestedInIsolation() {
        assertTrue(AlligatorEngine.isMouthReentry(true, true, true, true, true))
        assertEquals(false, AlligatorEngine.isMouthReentry(false, true, true, true, true))
    }

    @Test
    fun alligatorContinuationRuleIsTestedInIsolation() {
        assertTrue(AlligatorEngine.isContinuation(true, true, true, 0.25, true))
        assertEquals(false, AlligatorEngine.isContinuation(true, true, true, 0.10, true))
    }

    @Test
    fun alligatorJawBreakoutRuleIsTestedInIsolation() {
        assertTrue(
            AlligatorEngine.isJawBreakout(
                previousClose = 99.0, currentClose = 101.0,
                previousJaw = 100.0, jaw = 100.1, atr = 1.0,
                bullish = true, favorableBody = true, closeBeyondPrevious = true,
                withinTeethBuffer = true, notOverextended = true
            )
        )
        assertEquals(
            false,
            AlligatorEngine.isJawBreakout(
                previousClose = 101.0, currentClose = 101.2,
                previousJaw = 100.0, jaw = 100.1, atr = 1.0,
                bullish = true, favorableBody = true, closeBeyondPrevious = true,
                withinTeethBuffer = true, notOverextended = true
            )
        )
    }

    @Test
    fun alligatorLipsTeethCrossRuleIsTestedInIsolation() {
        assertTrue(
            AlligatorEngine.isLipsTeethCross(
                previousLips = 99.8, previousTeeth = 100.0,
                lips = 101.0, teeth = 100.5, jaw = 100.0,
                bullish = true, favorableBody = true, closeBeyondLips = true,
                closeBeyondPrevious = true, notOverextended = true
            )
        )
        assertEquals(
            false,
            AlligatorEngine.isLipsTeethCross(
                previousLips = 100.1, previousTeeth = 100.0,
                lips = 101.0, teeth = 100.5, jaw = 100.0,
                bullish = true, favorableBody = true, closeBeyondLips = true,
                closeBeyondPrevious = true, notOverextended = true
            )
        )
    }

    @Test
    fun ema20PullbackPatternCanBeTriggeredAlone() {
        val candles = rising(slope = 0.05)
        val fast = ema(candles.map { it.close }, 20).last()
        val close = candles.last().close
        candles[candles.lastIndex] = AlligatorCandle(
            close - 0.12, close + 0.18, fast + 0.05, close
        )
        val result = EmaPullbackEngine.evaluatePattern(candles, EmaEntryPattern.EMA20_PULLBACK)
        assertNotNull(result)
        assertEquals(AlligatorDirection.CALL, result!!.direction)
        assertEquals(EmaEntryPattern.EMA20_PULLBACK.label, result.setup)
    }

    @Test
    fun ema50ReclaimPatternCanBeTriggeredAlone() {
        val candles = rising(90, 0.22)
        val previous = candles[candles.lastIndex - 1]
        candles[candles.lastIndex - 1] = AlligatorCandle(
            previous.open, maxOf(previous.open, 110.0) + 0.48,
            minOf(previous.open, 110.0) - 0.48, 110.0
        )
        candles[candles.lastIndex] = AlligatorCandle(117.0, 117.68, 116.42, 117.2)
        val result = EmaPullbackEngine.evaluatePattern(candles, EmaEntryPattern.EMA50_RECLAIM)
        assertNotNull(result)
        assertEquals(AlligatorDirection.CALL, result!!.direction)
    }

    @Test
    fun emaCrossRetestPatternCanBeTriggeredAlone() {
        val values = (0 until 70).map { 130.0 - it * 0.12 } +
            (0 until 20).map { 130.0 - 69 * 0.12 + it * 0.40 }
        val candles = values.mapIndexed { i, close ->
            val open = close - 0.15
            AlligatorCandle(open, close + 0.25, close - 0.25, close)
        }.toMutableList()
        val initialFast = ema(candles.map { it.close }, 20).last()
        val close = initialFast + 0.725 * 0.40
        // First set the closed price; the EMA itself depends on that close.
        candles[candles.lastIndex] = AlligatorCandle(
            close - 0.10, close + 0.15, close - 0.20, close
        )
        val currentFast = ema(candles.map { it.close }, 20).last()
        candles[candles.lastIndex] = AlligatorCandle(
            close - 0.10, close + 0.15, currentFast + 0.05, close
        )
        val result = EmaPullbackEngine.evaluatePattern(candles, EmaEntryPattern.CROSS_RETEST)
        assertNotNull(result)
        assertEquals(AlligatorDirection.CALL, result!!.direction)
        assertEquals(MarketRegime.ORDERLY_TREND, MarketRegimeClassifier.classify(candles))
    }

    @Test
    fun bollingerOuterBandRejectionPatternCanBeTriggeredAlone() {
        val candles = range()
        val tail = listOf(99.9, 99.8, 99.7, 99.6, 99.5, 99.4)
        for ((offset, close) in tail.withIndex()) {
            val i = 63 + offset
            val open = close + 0.08
            candles[i] = AlligatorCandle(open, open + 0.12, close - 0.12, close)
        }
        val (_, _, lower) = bands(candles, candles.lastIndex - 1)
        val close = lower + 0.15
        candles[candles.lastIndex] = AlligatorCandle(
            close - 0.08, close + 0.12, lower - 0.25, close
        )
        val result = BollingerReversalEngine.evaluatePattern(candles, BollingerEntryPattern.OUTER_BAND_REJECTION)
        assertNotNull(result)
        assertEquals(AlligatorDirection.CALL, result!!.direction)
    }

    @Test
    fun bollingerMidBandReclaimPatternCanBeTriggeredAlone() {
        val candles = range()
        val tail = listOf(99.66, 99.56, 99.46, 99.54, 99.62, 99.52)
        for ((offset, close) in tail.withIndex()) {
            val i = 63 + offset
            val open = close + if (i % 2 == 0) -0.04 else 0.04
            candles[i] = AlligatorCandle(open, maxOf(open, close) + 0.10, minOf(open, close) - 0.10, close)
        }
        val (middle, upper, _) = bands(candles, candles.lastIndex - 1)
        val close = middle + 0.03
        candles[candles.lastIndex] = AlligatorCandle(
            middle - 0.02, close + 0.10, middle - 0.08, close
        )
        assertTrue(close < upper)
        val result = BollingerReversalEngine.evaluatePattern(candles, BollingerEntryPattern.MID_BAND_RECLAIM)
        assertNotNull(result)
        assertEquals(AlligatorDirection.CALL, result!!.direction)
    }

    @Test
    fun bollingerSqueezeReleasePatternCanBeTriggeredAlone() {
        val candles = (0 until 64).map { i ->
            val close = if (i < 40) 100.0 + sin(i * 1.1) * 0.65
                else 100.0 + ((i % 3) - 1) * 0.01
            val open = close + if (i % 2 == 0) -0.02 else 0.02
            AlligatorCandle(open, maxOf(open, close) + 0.04, minOf(open, close) - 0.04, close)
        }.toMutableList()
        candles += AlligatorCandle(99.96, 100.25, 99.85, 100.05)
        val result = BollingerReversalEngine.evaluatePattern(candles, BollingerEntryPattern.SQUEEZE_RELEASE)
        assertNotNull(result)
        assertEquals(AlligatorDirection.CALL, result!!.direction)
    }

    @Test
    fun donchianCloseBreakoutPatternCanBeTriggeredAlone() {
        val candles = tight()
        candles += AlligatorCandle(100.00, 100.22, 99.98, 100.17)
        val result = DonchianBreakoutEngine.evaluatePattern(candles, DonchianEntryPattern.CHANNEL_CLOSE_BREAKOUT)
        assertNotNull(result)
        assertEquals(AlligatorDirection.CALL, result!!.direction)
    }

    @Test
    fun donchianBreakoutRetestPatternCanBeTriggeredAlone() {
        val candles = tight()
        candles += AlligatorCandle(100.00, 100.28, 99.98, 100.22)
        candles += AlligatorCandle(100.12, 100.22, 100.03, 100.16)
        val result = DonchianBreakoutEngine.evaluatePattern(candles, DonchianEntryPattern.BREAKOUT_RETEST)
        assertNotNull(result)
        assertEquals(AlligatorDirection.CALL, result!!.direction)
    }

    @Test
    fun donchianSqueezeExpansionPatternCanBeTriggeredAlone() {
        val candles = tight()
        candles += AlligatorCandle(100.00, 100.22, 99.98, 100.17)
        val result = DonchianBreakoutEngine.evaluatePattern(candles, DonchianEntryPattern.SQUEEZE_EXPANSION)
        assertNotNull(result)
        assertEquals(AlligatorDirection.CALL, result!!.direction)
    }

    @Test
    fun singleSwingFailurePatternCanBeTriggeredAloneWithoutEqualHighClusters() {
        val candles = (0 until 70).map { i ->
            val close = 100.0 + i * 0.20
            AlligatorCandle(close + 0.02, close + 0.05, close - 0.05, close)
        }.toMutableList()
        candles += AlligatorCandle(113.95, 114.35, 113.65, 113.75)
        val result = FalseBreakoutEngine.evaluatePattern(
            candles, FalseBreakoutEntryPattern.SWING_FAILURE
        )
        assertNotNull(result)
        assertEquals(AlligatorDirection.PUT, result!!.direction)
    }

    @Test
    fun equalHighLowLiquiditySweepPatternCanBeTriggeredAlone() {
        val candles = MutableList(70) {
            AlligatorCandle(100.0, 100.20, 99.80, 100.0)
        }
        candles += AlligatorCandle(100.08, 100.72, 99.98, 100.04)
        val result = FalseBreakoutEngine.evaluatePattern(candles, FalseBreakoutEntryPattern.EQUAL_LEVEL_SWEEP)
        assertNotNull(result)
        assertEquals(AlligatorDirection.PUT, result!!.direction)
    }

    @Test
    fun twoCandleFalseBreakoutConfirmationCanBeTriggeredAlone() {
        val candles = MutableList(70) {
            AlligatorCandle(100.0, 100.20, 99.80, 100.0)
        }
        candles += AlligatorCandle(100.25, 100.72, 100.05, 100.10)
        candles += AlligatorCandle(100.08, 100.10, 99.80, 99.90)
        val result = FalseBreakoutEngine.evaluatePattern(
            candles, FalseBreakoutEntryPattern.TWO_CANDLE_CONFIRMATION
        )
        assertNotNull(result)
        assertEquals(AlligatorDirection.PUT, result!!.direction)
    }

    @Test
    fun allPatternsRejectInvalidPriceData() {
        val invalid = MutableList(60) { AlligatorCandle(100.0, 99.0, 101.0, 100.0) }
        assertNull(EmaPullbackEngine.evaluatePattern(invalid, EmaEntryPattern.EMA20_PULLBACK))
        assertNull(BollingerReversalEngine.evaluatePattern(invalid, BollingerEntryPattern.OUTER_BAND_REJECTION))
        assertNull(DonchianBreakoutEngine.evaluatePattern(invalid, DonchianEntryPattern.CHANNEL_CLOSE_BREAKOUT))
        assertNull(FalseBreakoutEngine.evaluatePattern(invalid, FalseBreakoutEntryPattern.SWING_FAILURE))
    }
}
