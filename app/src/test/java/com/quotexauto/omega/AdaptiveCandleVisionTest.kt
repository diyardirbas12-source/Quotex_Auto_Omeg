package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveCandleVisionTest {
    @Test
    fun estimatesStandardRedGreenPalette() {
        val pixels = IntArray(400) { if (it % 2 == 0) 0xFF25D05A.toInt() else 0xFFFF3434.toInt() }
        val palette = AdaptiveCandlePalette.estimate(pixels)
        assertTrue(palette.adaptive)
        assertEquals(1, palette.classify(0xFF25D05A.toInt()))
        assertEquals(-1, palette.classify(0xFFFF3434.toInt()))
        assertEquals(0, palette.classify(0xFF808080.toInt()))
    }

    @Test
    fun adaptsToNonStandardBlueOrangePalette() {
        val blue = 0xFF2878F0.toInt()
        val orange = 0xFFF2B51C.toInt()
        val pixels = IntArray(500) { if (it % 2 == 0) blue else orange }
        val palette = AdaptiveCandlePalette.estimate(pixels)
        assertTrue(palette.adaptive)
        assertEquals(1, palette.classify(blue))
        assertEquals(-1, palette.classify(orange))
    }

    @Test
    fun candleIdentitySurvivesHorizontalZoomAndTranslation() {
        val tracker = CandleFrameTracker()
        val firstResult = tracker.update(sampleCandles(0))
        val secondResult = tracker.update(sampleCandles(180))
        assertEquals(10, firstResult.newTracks)
        assertEquals(10, secondResult.matched)
        assertEquals(firstResult.candles.map { it.trackId }, secondResult.candles.map { it.trackId })
    }

    @Test
    fun candleIdentitySurvivesVerticalAutoscaleAndPriceTranslation() {
        val tracker = CandleFrameTracker()
        val first = tracker.update(sampleCandles(0))
        val rescaled = sampleCandles(120).map { candle ->
            candle.copy(
                open = 180.0 + candle.open * 2.4,
                high = 180.0 + candle.high * 2.4,
                low = 180.0 + candle.low * 2.4,
                close = 180.0 + candle.close * 2.4
            )
        }
        val second = tracker.update(rescaled)
        assertEquals(10, first.newTracks)
        assertEquals(10, second.matched)
        assertEquals(first.candles.map { it.trackId }, second.candles.map { it.trackId })
    }

    @Test
    fun trackerCreatesNewIdsWhenCandleShapeChangesBeyondMatchThreshold() {
        val tracker = CandleFrameTracker()
        tracker.update(sampleCandles(0))
        val changed = sampleCandles(0).mapIndexed { index, candle ->
            if (index == 5) candle.copy(open = 75.0, close = 78.0, high = 79.0, low = 74.0, bullish = true)
            else candle
        }
        val result = tracker.update(changed)
        assertTrue(result.newTracks >= 1)
    }

    private fun sampleCandles(shift: Int): List<VisualCandle> =
        (0 until 10).map { index ->
            val close = 50.0 + index * 0.3
            val open = close - 0.12
            VisualCandle(index * 18 + shift, open, close + 0.2, open - 0.18, close, true, 6, 12, 5)
        }
    @Test
    fun oppositeCandleColorsAreNotMergedIntoOneComponent() {
        assertTrue(belongsToSameCandleComponent(1, 1))
        assertTrue(belongsToSameCandleComponent(-1, -1))
        org.junit.Assert.assertFalse(belongsToSameCandleComponent(1, -1))
        org.junit.Assert.assertFalse(belongsToSameCandleComponent(-1, 1))
        org.junit.Assert.assertFalse(belongsToSameCandleComponent(0, 1))
    }

}
