package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class ProfessionalStrategyQualityGateTest {
    @Test
    fun eachStrategyFamilyOwnsASeparateNativeScoreFloor() {
        assertEquals(53, ProfessionalStrategyQualityGate.baseEngineScore("T01"))
        assertEquals(50, ProfessionalStrategyQualityGate.baseEngineScore("R01"))
        assertEquals(51, ProfessionalStrategyQualityGate.baseEngineScore("B07"))
        assertEquals(50, ProfessionalStrategyQualityGate.baseEngineScore("V06"))
        assertEquals(52, ProfessionalStrategyQualityGate.baseEngineScore("M01"))
        assertTrue(
            ProfessionalStrategyQualityGate.baseEngineScore("T01") !=
                ProfessionalStrategyQualityGate.baseEngineScore("R01")
        )
    }

    @Test
    fun familyMappingKeepsSpecialistStrategiesIndependent() {
        assertEquals(IndependentStrategyFamily.TREND, ProfessionalStrategyQualityGate.familyFor("ALLIGATOR"))
        assertEquals(IndependentStrategyFamily.TREND, ProfessionalStrategyQualityGate.familyFor("SUPERTREND"))
        assertEquals(IndependentStrategyFamily.RANGE, ProfessionalStrategyQualityGate.familyFor("BOLLINGER"))
        assertEquals(IndependentStrategyFamily.MOMENTUM, ProfessionalStrategyQualityGate.familyFor("MACD_HISTOGRAM"))
        assertEquals(IndependentStrategyFamily.REVERSAL, ProfessionalStrategyQualityGate.familyFor("V06"))
    }

    @Test
    fun healthyTrendContinuationPassesItsOwnProfileWithoutNeedingEveryConfluence() {
        val bars = trendBars(80)
        val last = bars.last()
        val trigger = candle(81, last.close, last.close + 0.0010, last.close + 0.0014, last.close - 0.0069)
        val assessment = ProfessionalStrategyQualityGate.evaluate(
            "T01", bars, trigger, decision("UP", "Donchian Trend Continuation")
        )
        assertTrue(assessment.reason, assessment.accepted)
        assertEquals(IndependentStrategyFamily.TREND, assessment.family)
    }

    @Test
    fun strongOpposingTriggerIsBlockedForTheSelectedStrategyOnly() {
        val bars = trendBars(80)
        val last = bars.last()
        val trigger = candle(81, last.close + 0.0007, last.close - 0.0007, last.close + 0.00075, last.close - 0.00075)
        val assessment = ProfessionalStrategyQualityGate.evaluate(
            "T01", bars, trigger, decision("UP", "Donchian Trend Continuation")
        )
        assertFalse(assessment.accepted)
        assertTrue(assessment.blockers.any { it.contains("معاكس") })
    }

    @Test
    fun differentFamiliesApplyDifferentConfluenceRequirements() {
        val bars = trendBars(80)
        val last = bars.last()
        val trigger = candle(81, last.close, last.close + 0.0010, last.close + 0.0014, last.close - 0.0069)
        val trend = ProfessionalStrategyQualityGate.evaluate(
            "T01", bars, trigger, decision("UP", "Donchian Trend Continuation")
        )
        val reversal = ProfessionalStrategyQualityGate.evaluate(
            "V06", bars, trigger, decision("UP", "Liquidity-Sweep Reversal")
        )
        assertTrue(trend.accepted)
        assertFalse(reversal.accepted)
        assertEquals(IndependentStrategyFamily.TREND, trend.family)
        assertEquals(IndependentStrategyFamily.REVERSAL, reversal.family)
    }

    @Test
    fun trendRangeBreakoutReversalAndMomentumProfilesEachAcceptTheirOwnSetup() {
        val trend = trendBars(80)
        val trendLast = trend.last()
        val trendTrigger = candle(
            81, trendLast.close, trendLast.close + 0.0010,
            trendLast.close + 0.0014, trendLast.close - 0.0069
        )

        val momentum = ProfessionalStrategyQualityGate.evaluate(
            "M01", trend, trendTrigger, decision("UP", "ROC Zero-Cross Momentum")
        )
        val breakout = ProfessionalStrategyQualityGate.evaluate(
            "B07", trend, trendTrigger, decision("UP", "Donchian 20-Bar Breakout")
        )

        val range = rangeBars(80)
        val rangeLast = range.last()
        val rangeTrigger = candle(
            81, rangeLast.close, rangeLast.close + 0.03,
            rangeLast.close + 0.05, rangeLast.close - 0.07
        )
        val meanReversion = ProfessionalStrategyQualityGate.evaluate(
            "BOLLINGER", range, rangeTrigger,
            decision("UP", BollingerBandsOnlyStrategy.NAME)
        )
        val reversal = ProfessionalStrategyQualityGate.evaluate(
            "V06", range, rangeTrigger, decision("UP", "Liquidity-Sweep Reversal")
        )

        assertTrue("Momentum profile rejected: ${momentum.reason}", momentum.accepted)
        assertTrue("Breakout profile rejected: ${breakout.reason}", breakout.accepted)
        assertTrue("Range profile rejected: ${meanReversion.reason}", meanReversion.accepted)
        assertTrue("Reversal profile rejected: ${reversal.reason}", reversal.accepted)
    }

    @Test
    fun manualStrategyCannotPassAnAbnormallyExpandedLastClosedCandle() {
        val bars = trendBars(80).toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = candle(
            last.x, last.open, last.close,
            last.close + 0.02, last.open - 0.02
        )
        val trigger = candle(
            last.x + 1, bars.last().close,
            bars.last().close + 0.001,
            bars.last().close + 0.0014,
            bars.last().close - 0.0069
        )
        val assessment = ProfessionalStrategyQualityGate.evaluate(
            "T01", bars, trigger, decision("UP", "Donchian Trend Continuation")
        )
        assertFalse(assessment.accepted)
        assertTrue(assessment.blockers.any { it.contains("الشمعة المغلقة الأخيرة شاذة الحجم") })
    }

    @Test
    fun manualStrategyCannotPassAnAbnormallyExpandedTriggerCandle() {
        val bars = trendBars(80)
        val last = bars.last()
        val normalAtr = bars.takeLast(14).map { it.high - it.low }.average()
        val trigger = candle(
            81,
            last.close,
            last.close + normalAtr * 3.0,
            last.close + normalAtr * 3.1,
            last.close - normalAtr * 0.1
        )
        val assessment = ProfessionalStrategyQualityGate.evaluate(
            "T01", bars, trigger, decision("UP", "Donchian Trend Continuation")
        )
        assertFalse(assessment.accepted)
        assertTrue(assessment.blockers.any { it.contains("شاذة الحجم") })
    }

    @Test
    fun unknownIdsAndMismatchedStrategyNamesCannotBorrowAnotherProfile() {
        assertEquals(null, ProfessionalStrategyQualityGate.familyFor("T99_UNKNOWN"))
        val bars = trendBars(80)
        val last = bars.last()
        val trigger = candle(81, last.close, last.close + 0.0010, last.close + 0.0014, last.close - 0.0069)
        val mismatch = ProfessionalStrategyQualityGate.evaluate(
            "T01", bars, trigger, decision("UP", "Bollinger Bands Reversal")
        )
        assertFalse(mismatch.accepted)
        assertTrue(mismatch.blockers.any { it.contains("اسم") })
    }

    @Test
    fun malformedOrUnknownCandidateCannotPassProfessionalValidation() {
        val bars = trendBars(80)
        val last = bars.last()
        val trigger = candle(81, last.close, last.close + 0.0005, last.close + 0.0008, last.close - 0.0065)
        val unknown = ProfessionalStrategyQualityGate.evaluate(
            "UNKNOWN", bars, trigger, decision("UP", "Unknown")
        )
        val malformed = ProfessionalStrategyQualityGate.evaluate(
            "T01", bars.take(20), trigger, decision("UP", "Trend")
        )
        assertFalse(unknown.accepted)
        assertFalse(malformed.accepted)
    }

    private fun decision(direction: String, name: String) = IndicatorDecision(
        signal = direction,
        rsi = null,
        emaTrend = "غير مستخدم",
        macdTrend = "غير مستخدم",
        reason = "اختبار",
        closedCandles = 80,
        strengthScore = 78,
        strategyName = name,
        marketRegime = "اتجاهي"
    )

    private fun trendBars(count: Int): List<VisualCandle> = (0 until count).map { index ->
        val close = 100.0 + index * 0.001
        val open = close - 0.0006
        // Modest upper wick avoids manufacturing a repeated false-breakout pattern.
        // The lower rejection tail keeps ATR realistic without hiding the rising closes.
        candle(index, open, close, close + 0.0004, open - 0.0064)
    }

    private fun rangeBars(count: Int): List<VisualCandle> = (0 until count).map { index ->
        val angle = (index - (count - 1)) * 0.45 - PI / 2.0
        val close = 100.0 + sin(angle) * 0.20
        val open = 100.0 + sin(angle - 0.45) * 0.20
        candle(
            index, open, close,
            maxOf(open, close) + 0.04,
            minOf(open, close) - 0.04
        )
    }

    private fun candle(
        x: Int,
        open: Double,
        close: Double,
        high: Double,
        low: Double
    ) = VisualCandle(x, open, high, low, close, close >= open)
}
