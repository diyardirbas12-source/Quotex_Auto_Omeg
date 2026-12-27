package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartRegionDetectorTest {
    @Test
    fun selectsBroadCandleChartBandAndRejectsShortUiAndIndicatorBands() {
        val width = 500
        val height = 800
        val pixels = IntArray(width * height) { 0xFF101820.toInt() }
        val palette = AdaptiveCandlePalette.standard()
        val candleColors = intArrayOf(0xFF25D05A.toInt(), 0xFFFF3434.toInt())
        val xPositions = intArrayOf(80, 160, 240, 320, 400)

        // Small saturated toolbar/button text at the top.
        for (y in 18..34) {
            xPositions.forEachIndexed { index, x ->
                pixels[y * width + x] = candleColors[index % candleColors.size]
            }
        }

        // Main chart with a dense repeated vertical distribution of candle colours.
        for (y in 100..430) {
            xPositions.forEachIndexed { index, x ->
                pixels[y * width + x] = candleColors[(index + y / 30) % candleColors.size]
            }
        }

        // A short lower indicator/legend band must not replace the chart region.
        for (y in 540..620) {
            xPositions.forEachIndexed { index, x ->
                pixels[y * width + x] = candleColors[index % candleColors.size]
            }
        }

        val region = ChartRegionDetector.detect(pixels, width, height, palette)
        assertNotNull(region)
        assertTrue(region!!.top in 95..105)
        assertTrue(region.bottomExclusive in 425..435)
        assertTrue(region.height > height * 0.30)
    }

    @Test
    fun fallsBackWhenOnlySmallUiColourPatchesExist() {
        val width = 480
        val height = 720
        val pixels = IntArray(width * height) { 0xFF101820.toInt() }
        for (y in 12..38) {
            for (x in 40..100 step 10) pixels[y * width + x] = 0xFF25D05A.toInt()
        }

        val region = ChartRegionDetector.detect(
            pixels,
            width,
            height,
            AdaptiveCandlePalette.standard()
        )
        assertEquals(null, region)
    }
}
