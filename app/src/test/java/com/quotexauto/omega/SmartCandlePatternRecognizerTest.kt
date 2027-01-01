package com.quotexauto.omega

import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCandlePatternRecognizerTest {
    @Test
    fun recognisesDojiAndHammer() {
        val history = (0 until 3).map { i ->
            VisualCandle(i, 50.0, 50.2, 49.8, 50.0, true)
        }
        val doji = SmartCandlePatternRecognizer.recognize(
            history, VisualCandle(3, 50.0, 50.2, 49.8, 50.005, true)
        )
        assertTrue(doji.neutralPatterns.any { it.contains("دوجي") })

        val hammer = SmartCandlePatternRecognizer.recognize(
            history, VisualCandle(3, 50.15, 50.28, 49.70, 50.25, true)
        )
        assertTrue(hammer.bullishPatterns.contains("مطرقة"))
    }

    @Test
    fun recognisesBullishEngulfing() {
        val red = VisualCandle(2, 50.20, 50.24, 49.98, 50.00, false)
        val earlier = VisualCandle(1, 50.10, 50.25, 50.02, 50.18, true)
        val green = VisualCandle(3, 49.97, 50.28, 49.94, 50.26, true)
        val report = SmartCandlePatternRecognizer.recognize(listOf(earlier, red), green)
        assertTrue(report.bullishPatterns.contains("ابتلاع صاعد"))
    }
}
