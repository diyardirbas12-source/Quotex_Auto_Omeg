package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class EveryCandleForecastEngineTest {
    @Test
    fun forecastAlwaysReturnsOneDirectionAfterFortyValidClosedCandles() {
        val bars = trendBars(up = false)
        val last = bars.last()
        val forming = candle(
            last.x + 1,
            last.close,
            last.close + 0.00020,
            last.close - 0.00002,
            last.close + 0.00018
        )

        val forecast = EveryCandleForecastEngine.predict(bars, forming)

        assertNotNull(forecast)
        assertTrue(forecast!!.direction == "UP" || forecast.direction == "DOWN")
        assertTrue(forecast.strength in 0..100)
        assertTrue(forecast.grade.isNotBlank())
        assertTrue(forecast.explanation.contains("ليست احتمال نجاح"))
    }

    @Test
    fun directionalTrendProducesDirectionConsistentWithPersistentDownMove() {
        val bars = trendBars(up = false)
        val last = bars.last()
        val forming = candle(
            last.x + 1,
            last.close,
            last.close + 0.00002,
            last.close - 0.00018,
            last.close - 0.00016
        )

        val forecast = EveryCandleForecastEngine.predict(bars, forming)

        assertNotNull(forecast)
        assertEquals("DOWN", forecast!!.direction)
    }

    @Test
    fun insufficientOrInvalidChartHistoryDoesNotInventForecast() {
        val bars = trendBars(up = true)
        val last = bars.last()
        val forming = candle(last.x + 1, last.close,
            last.close + 0.0001, last.close - 0.0001, last.close)
        assertNull(EveryCandleForecastEngine.predict(bars.take(39), forming))
        assertNull(EveryCandleForecastEngine.predict(bars, null))
        assertNull(
            EveryCandleForecastEngine.predict(
                bars,
                forming.copy(high = Double.NaN)
            )
        )
    }

    @Test
    fun forecastLatchKeepsOneImmutableDirectionForTargetMinuteAndPair() {
        val latch = MinuteForecastLatch()
        val first = CandleForecast("UP", 61, "متوسط", "اتجاه صاعد", "test")
        val second = CandleForecast("DOWN", 80, "قوي نسبيًا", "زخم هابط", "test")

        assertTrue(latch.lock("EURUSD", 900L, first))
        assertFalse(latch.lock("EURUSD", 900L, second))
        assertEquals(first, latch.current("EURUSD", 900L))
        assertTrue(latch.lock("EURUSD", 901L, second))
        assertEquals(second, latch.current("EURUSD", 901L))
        assertNull(latch.current("GBPUSD", 901L))
    }

    private fun trendBars(up: Boolean): List<VisualCandle> = (0 until 70).map { index ->
        val drift = if (up) 1.0 else -1.0
        val close = 1.0 + drift * index * 0.00055 + sin(index * 0.35) * 0.000025
        val open = close - drift * 0.00008
        candle(
            index,
            open,
            max(open, close) + 0.00010,
            min(open, close) - 0.00010,
            close
        )
    }

    private fun candle(
        index: Int,
        open: Double,
        high: Double,
        low: Double,
        close: Double
    ) = VisualCandle(
        x = index,
        open = open,
        high = high,
        low = low,
        close = close,
        bullish = close >= open
    )
}
