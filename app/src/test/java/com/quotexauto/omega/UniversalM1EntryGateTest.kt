package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class UniversalM1EntryGateTest {
    private fun candidate(
        direction: String,
        familyName: String = "Alligator Trend Continuation",
        regime: String = "اتجاه واضح",
        score: Int = 88
    ) = IndicatorEngine.waitDecision("test", 60).copy(
        signal = direction,
        strategyName = familyName,
        marketRegime = regime,
        strengthScore = score
    )

    @Test
    fun acceptsFreshDirectionalContinuationWithARecentPullback() {
        val closed = healthyUptrend()
        val last = closed.last()
        val forming = VisualCandle(
            x = last.x + 1,
            open = last.close,
            high = last.close + 0.16,
            low = last.close - 0.04,
            close = last.close + 0.14,
            bullish = true
        )
        val result = UniversalM1EntryGate.evaluate(candidate("UP"), closed, forming)
        assertTrue(result.accepted)
        assertTrue(result.adjustedScore >= UniversalM1EntryGate.DEFAULT_MIN_SCORE)
    }

    @Test
    fun rejectsLateExtendedTrendMoveForEveryTrendFamily() {
        val closed = extendedDowntrend()
        val last = closed.last()
        val forming = VisualCandle(
            x = last.x + 1,
            open = last.close,
            high = last.close + 0.03,
            low = last.close - 0.12,
            close = last.close - 0.10,
            bullish = false
        )
        val strategies = listOf(
            "Alligator Trend Continuation",
            MovingAverageOnlyStrategy.NAME,
            "Supertrend ATR Continuation",
            "Aroon Trend Cross",
            "Elder Impulse System"
        )
        strategies.forEach { name ->
            val result = UniversalM1EntryGate.evaluate(
                candidate("DOWN", name, "اتجاه واضح"), closed, forming
            )
            assertFalse("Expected late trend signal from $name to be blocked: ${result.reason}", result.accepted)
        }
    }

    @Test
    fun rejectsDownEntryDirectlyAboveLocalSupport() {
        val closed = flatRangeAtSupport()
        val last = closed.last()
        val forming = VisualCandle(
            x = last.x + 1,
            open = last.close,
            high = last.close + 0.06,
            low = 99.46,
            close = 99.53,
            bullish = false
        )
        val result = UniversalM1EntryGate.evaluate(candidate("DOWN"), closed, forming)
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("دعم"))
    }

    @Test
    fun rejectsWeakOrNonProgressingTriggerCandle() {
        val closed = healthyUptrend()
        val last = closed.last()
        val weak = VisualCandle(
            x = last.x + 1,
            open = last.close,
            high = last.close + 0.12,
            low = last.close - 0.02,
            close = last.close + 0.005,
            bullish = true
        )
        val result = UniversalM1EntryGate.evaluate(candidate("UP"), closed, weak)
        assertFalse(result.accepted)
    }

    @Test
    fun familyDetectionUsesCatalogueMetadataForAllFiveFamilies() {
        IndependentStrategyCatalogue.all().forEach { engine ->
            val expected = when (engine.family) {
                IndependentStrategyFamily.TREND -> TrioGateFamily.TREND
                IndependentStrategyFamily.RANGE -> TrioGateFamily.RANGE
                IndependentStrategyFamily.BREAKOUT -> TrioGateFamily.BREAKOUT
                IndependentStrategyFamily.REVERSAL -> TrioGateFamily.REVERSAL
                IndependentStrategyFamily.MOMENTUM -> TrioGateFamily.MOMENTUM
            }
            assertEquals("Wrong family for ${engine.id}: ${engine.name}", expected,
                UniversalM1EntryGate.strategyFamily(candidate("DOWN", engine.name)))
        }

        assertEquals(TrioGateFamily.TREND,
            UniversalM1EntryGate.strategyFamily(candidate("DOWN", "Alligator")))
        assertEquals(TrioGateFamily.MOMENTUM,
            UniversalM1EntryGate.strategyFamily(candidate("DOWN", "MACD Histogram", "زخم سعري")))
        assertEquals(TrioGateFamily.TREND,
            UniversalM1EntryGate.strategyFamily(candidate("DOWN", "Supertrend", "اتجاه واضح")))
        assertEquals(TrioGateFamily.RANGE,
            UniversalM1EntryGate.strategyFamily(candidate("DOWN", BollingerBandsOnlyStrategy.NAME, "سوق عرضي")))
        assertEquals(TrioGateFamily.TREND,
            UniversalM1EntryGate.strategyFamily(candidate("DOWN", MovingAverageOnlyStrategy.NAME, "اتجاه واضح")))
    }

    @Test
    fun reversalEnginesAreNotMistakenForTrendEnginesOnExtendedMoves() {
        val closed = extendedDowntrend()
        val last = closed.last()
        val forming = VisualCandle(
            x = last.x + 1,
            open = last.close,
            high = last.close + 0.03,
            low = last.close - 0.18,
            close = last.close - 0.15,
            bullish = false
        )
        val reversalName = IndependentStrategyCatalogue.byId("V05")!!.name
        val result = UniversalM1EntryGate.evaluate(
            candidate("DOWN", reversalName, "انعكاس", 92), closed, forming
        )
        assertFalse(result.reason.contains("دخول متأخر"))
        assertFalse(result.reason.contains("مطاردة موجة مكتملة"))
    }

    private fun healthyUptrend(): List<VisualCandle> = (0 until 60).map { index ->
        val close = 100.0 + index * 0.025 + sin(index * 0.80) * 0.10
        val isPullback = index == 58
        val open = if (isPullback) close + 0.12 else close - 0.12
        val high = maxOf(open, close) + 0.10
        val low = minOf(open, close) - 0.10
        VisualCandle(index, open, high, low, close, close >= open)
    }

    private fun extendedDowntrend(): List<VisualCandle> = (0 until 60).map { index ->
        val close = 150.0 - index * 0.34
        val open = close + 0.20
        VisualCandle(
            x = index,
            open = open,
            high = open + 0.12,
            low = close - 0.12,
            close = close,
            bullish = false
        )
    }

    private fun flatRangeAtSupport(): List<VisualCandle> = (0 until 60).map { index ->
        val close = 100.0 + if (index % 2 == 0) 0.04 else -0.04
        val open = if (index % 2 == 0) close - 0.08 else close + 0.08
        VisualCandle(
            x = index,
            open = open,
            high = 100.50,
            low = 99.50,
            close = close,
            bullish = close >= open
        )
    }
}
