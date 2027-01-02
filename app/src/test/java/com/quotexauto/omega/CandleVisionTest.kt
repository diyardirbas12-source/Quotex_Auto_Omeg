package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleVisionTest {
    private val background = 0xFF1D2130.toInt()
    private val green = 0xFF20AF60.toInt()
    private val red = 0xFFE6574F.toInt()

    private fun syntheticChart(
        count: Int,
        width: Int,
        height: Int,
        spacing: Int,
        bodyWidth: Int,
        sameColourPairs: Boolean = true,
        priceLineY: Int? = null
    ): IntArray {
        val pixels = IntArray(width * height) { background }
        for (index in 0 until count) {
            val center = 14 + index * spacing
            val bodyTop = 28 + (index * 17 % 88)
            val bodyBottom = bodyTop + 9 + (index * 7 % 22)
            val colourIndex = if (sameColourPairs) index / 2 else index
            val candleColour = if (colourIndex % 2 == 0) green else red
            val wickTop = (bodyTop - 5 - index % 4).coerceAtLeast(3)
            val wickBottom = (bodyBottom + 4 + index % 3).coerceAtMost(height - 4)

            for (y in wickTop..wickBottom) {
                pixels[y * width + center] = candleColour
            }
            val left = center - bodyWidth / 2
            val right = left + bodyWidth - 1
            for (y in bodyTop..bodyBottom) {
                for (x in left..right) {
                    pixels[y * width + x] = candleColour
                }
            }
        }
        if (priceLineY != null && priceLineY in 0 until height) {
            for (x in 0 until width) {
                pixels[priceLineY * width + x] = 0xFF858A95.toInt()
            }
        }
        return pixels
    }

    @Test
    fun separatesAdjacentCandlesIncludingSameColourBodies() {
        val width = 560
        val height = 220
        val pixels = syntheticChart(
            count = 60,
            width = width,
            height = height,
            spacing = 8,
            bodyWidth = 7,
            sameColourPairs = true
        )

        val result = CandleVision.analyzePixels(width, height, pixels)

        assertTrue("Detected fewer than 55 of 60 adjacent candles: " + result.candles.size,
            result.candles.size >= 55)
        assertTrue(result.candles.all { it.isValid() })
        assertTrue(result.reason.contains("60") || result.reason.contains("شمعة"))
    }


    @Test
    fun horizontalPriceLineDoesNotSplitOneCandleIntoTwoBodies() {
        val width = 560
        val height = 220
        val cleanPixels = syntheticChart(
            count = 60,
            width = width,
            height = height,
            spacing = 8,
            bodyWidth = 7,
            sameColourPairs = true
        )
        val linePixels = syntheticChart(
            count = 60,
            width = width,
            height = height,
            spacing = 8,
            bodyWidth = 7,
            sameColourPairs = true,
            priceLineY = 100
        )

        val clean = CandleVision.analyzePixels(width, height, cleanPixels)
        val withLine = CandleVision.analyzePixels(width, height, linePixels)

        assertEquals(clean.candles.size, withLine.candles.size)
        assertTrue(withLine.candles.size >= 55)
        clean.candles.zip(withLine.candles).forEach { (expected, actual) ->
            assertEquals(expected.open, actual.open, 0.5)
            assertEquals(expected.close, actual.close, 0.5)
        }
    }

    @Test
    fun reportsInsufficientCandlesWithActualDetectedCount() {
        val width = 260
        val height = 220
        val pixels = syntheticChart(
            count = 20,
            width = width,
            height = height,
            spacing = 10,
            bodyWidth = 7,
            sameColourPairs = false
        )

        val result = CandleVision.analyzePixels(width, height, pixels)

        assertEquals(20, result.candles.size)
        assertTrue(result.reason.contains("20"))
        assertTrue(result.reason.contains("31"))
    }

    @Test
    fun defaultChartRegionTargetsTheLandscapeQuotexChart() {
        val region = ChartRegion()

        assertEquals(0.12f, region.leftPercent, 0.0001f)
        assertEquals(0.28f, region.topPercent, 0.0001f)
        assertEquals(0.60f, region.rightPercent, 0.0001f)
        assertEquals(0.89f, region.bottomPercent, 0.0001f)
    }
}
