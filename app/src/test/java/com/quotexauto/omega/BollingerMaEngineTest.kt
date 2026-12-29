package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class BollingerMaEngineTest {
    private fun tuning(@Suppress("UNUSED_PARAMETER") setup: String) =
        BollingerMaAdaptiveLearner.Tuning(
            minimumScore = 72,
            minimumBodyRatio = 0.22,
            pullbackToleranceAtr = 0.36,
            maximumExtensionAtr = 1.80,
            examples = 0,
            winRate = null
        )

    @Test
    fun requiresFortyClosedCandlesBeforeCalculatingBandsOrAverages() {
        val result = BollingerMaEngine.evaluate(
            visibleClosedCandles = flatBars(39),
            formingCandle = null,
            quotexNowMillis = 1_800_000_000_000L + 30_000L,
            tuningForSetup = ::tuning,
            diagnosticBase = BollingerMaEngine.waitDecision("test")
        )

        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("40"))
    }

    @Test
    fun flatChartDoesNotProduceAnArtificialDirection() {
        val closed = flatBars(40)
        val forming = candle(400, 100.02, 100.17, 99.99, 100.12)

        val result = BollingerMaEngine.evaluate(
            visibleClosedCandles = closed,
            formingCandle = forming,
            quotexNowMillis = 1_800_000_000_000L + 30_000L,
            tuningForSetup = ::tuning,
            diagnosticBase = BollingerMaEngine.waitDecision("test")
        )

        assertEquals("SCAN", result.signal)
        assertEquals(BollingerMaEngine.STRATEGY_NAME, result.strategyName)
        assertTrue(result.reason.contains("BB/MA") || result.reason.contains("السوق"))
    }

    @Test
    fun smoothDirectionalTrendIsNotBlockedOnlyBecauseBollingerWidthIsLarge() {
        val closed = (0 until 40).map { index ->
            val close = 100.0 + index * 0.08
            candle(index * 10, close - 0.04, close + 0.08, close - 0.12, close)
        }
        val last = closed.last()
        val forming = candle(
            400, last.close, last.close + 0.16, last.close - 0.04, last.close + 0.12
        )

        val result = BollingerMaEngine.evaluate(
            visibleClosedCandles = closed,
            formingCandle = forming,
            quotexNowMillis = 1_800_000_000_000L + 30_000L,
            tuningForSetup = ::tuning,
            diagnosticBase = BollingerMaEngine.waitDecision("test")
        )

        assertEquals("اتجاه صاعد", result.marketRegime)
        assertEquals("SCAN", result.signal)
    }

    @Test
    fun rejectsMissingOrIrregularCandleSpacing() {
        val irregular = flatBars(40).mapIndexed { index, bar ->
            if (index >= 20) bar.copy(x = bar.x + 30) else bar
        }

        assertTrue(!BollingerMaEngine.hasConsistentHorizontalCadence(irregular))
        assertNull(
            BollingerMaEngine.mapClosedBarsToQuotexMinutes(
                irregular,
                1_800_000_000_000L + 30_000L
            )
        )
    }

    @Test
    fun mapsLastClosedCandleToPreviousUtcMinute() {
        val now = 1_800_000_000_000L + 37_000L
        val mapped = BollingerMaEngine.mapClosedBarsToQuotexMinutes(flatBars(40), now)

        assertNotNull(mapped)
        assertEquals(
            Math.floorDiv(now, 60_000L) * 60_000L - 60_000L,
            mapped!!.last().timestampMillis
        )
        assertEquals(60_000L, mapped.last().timestampMillis - mapped[mapped.lastIndex - 1].timestampMillis)
    }

    private fun flatBars(size: Int): List<VisualCandle> =
        (0 until size).map { index ->
            candle(index * 10, 100.0, 100.12, 99.88, 100.02)
        }

    private fun candle(index: Int, open: Double, high: Double, low: Double, close: Double) =
        VisualCandle(
            x = index,
            open = open,
            high = max(high, max(open, close)),
            low = min(low, min(open, close)),
            close = close,
            bullish = close >= open
        )
}
