package com.quotexauto.omega

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min

data class VisualCandle(
    val x: Int,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val bullish: Boolean
)

data class IndicatorDecision(
    val signal: String,
    val rsi: Double?,
    val emaTrend: String,
    val macdTrend: String,
    val reason: String,
    val closedCandles: Int
)

data class VisionAnalysis(
    val detectedCandles: Int,
    val decision: IndicatorDecision
)

object ChartVisionAnalyzer {
    fun analyze(bitmap: Bitmap): VisionAnalysis {
        val width = bitmap.width
        val height = bitmap.height
        if (width < 200 || height < 300) {
            return VisionAnalysis(0, IndicatorEngine.waitDecision("حجم الشاشة غير كافٍ", 0))
        }

        // Scan the chart's central area. Side panels, navigation and trade controls are excluded.
        val left = (width * 0.045f).toInt().coerceAtLeast(0)
        val right = (width * 0.91f).toInt().coerceAtMost(width)
        val top = (height * 0.17f).toInt().coerceAtLeast(0)
        val bottom = (height * 0.76f).toInt().coerceAtMost(height)
        val scanWidth = right - left
        val scanHeight = bottom - top
        if (scanWidth < 100 || scanHeight < 100) {
            return VisionAnalysis(0, IndicatorEngine.waitDecision("منطقة الرسم غير واضحة", 0))
        }

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val activeColumns = BooleanArray(scanWidth)

        for (x in 0 until scanWidth) {
            var colored = 0
            val absoluteX = left + x
            var y = top
            while (y < bottom) {
                if (isCandleColor(pixels[y * width + absoluteX])) colored++
                y++
            }
            activeColumns[x] = colored >= 2
        }

        val groups = mutableListOf<IntRange>()
        var groupStart = -1
        var lastActive = -1
        for (x in activeColumns.indices) {
            if (activeColumns[x]) {
                if (groupStart < 0) {
                    groupStart = x
                } else if (x - lastActive > 3) {
                    if (lastActive >= groupStart) groups.add(groupStart..lastActive)
                    groupStart = x
                }
                lastActive = x
            }
        }
        if (groupStart >= 0 && lastActive >= groupStart) groups.add(groupStart..lastActive)

        val candles = mutableListOf<VisualCandle>()
        for (group in groups) {
            val candleWidth = group.last - group.first + 1
            if (candleWidth !in 2..24) continue

            val rowCounts = IntArray(scanHeight)
            var green = 0
            var red = 0
            var minY = scanHeight
            var maxY = -1

            for (relativeX in group) {
                val absoluteX = left + relativeX
                for (relativeY in 0 until scanHeight) {
                    val color = pixels[(top + relativeY) * width + absoluteX]
                    val kind = candleColorKind(color)
                    if (kind != 0) {
                        rowCounts[relativeY]++
                        if (kind > 0) green++ else red++
                        minY = min(minY, relativeY)
                        maxY = max(maxY, relativeY)
                    }
                }
            }

            if (green + red < 5 || maxY <= minY) continue
            val rowThreshold = max(2, (candleWidth * 0.30f).toInt())
            var bodyTop = -1
            var bodyBottom = -1
            for (y in rowCounts.indices) {
                if (rowCounts[y] >= rowThreshold) {
                    if (bodyTop < 0) bodyTop = y
                    bodyBottom = y
                }
            }
            if (bodyTop < 0 || bodyBottom <= bodyTop) continue
            if (maxY - minY > scanHeight * 0.55f) continue

            val bullish = green >= red
            val openY: Double
            val closeY: Double
            if (bullish) {
                openY = (top + bodyBottom).toDouble()
                closeY = (top + bodyTop).toDouble()
            } else {
                openY = (top + bodyTop).toDouble()
                closeY = (top + bodyBottom).toDouble()
            }

            candles.add(
                VisualCandle(
                    x = left + (group.first + group.last) / 2,
                    open = -openY,
                    high = -(top + minY).toDouble(),
                    low = -(top + maxY).toDouble(),
                    close = -closeY,
                    bullish = bullish
                )
            )
        }

        val ordered = candles.sortedBy { it.x }
            .fold(mutableListOf<VisualCandle>()) { acc, candle ->
                if (acc.isEmpty() || candle.x - acc.last().x > 2) acc.add(candle)
                acc
            }

        // The rightmost candle is normally still forming on a live chart; exclude it.
        val closed = if (ordered.size > 1) ordered.dropLast(1) else emptyList()
        val decision = IndicatorEngine.evaluate(closed.map { it.close })
        return VisionAnalysis(ordered.size, decision)
    }

    private fun isCandleColor(color: Int): Boolean = candleColorKind(color) != 0

    // Quotex commonly uses green/red candles. Thresholds tolerate anti-aliasing and dark themes.
    private fun candleColorKind(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val green = g > 75 && g > r * 1.22 && g > b * 1.08
        val red = r > 90 && r > g * 1.25 && r > b * 1.12
        return when {
            green -> 1
            red -> -1
            else -> 0
        }
    }
}

object IndicatorEngine {
    private const val MIN_CLOSED_CANDLES = 40
    private const val RSI_PERIOD = 14

    fun evaluate(closes: List<Double>): IndicatorDecision {
        if (closes.size < MIN_CLOSED_CANDLES) {
            return waitDecision(
                "تحتاج إلى 40 شمعة مغلقة على الأقل؛ غيّر التكبير لإظهار شموع أكثر",
                closes.size
            )
        }

        val ema9 = emaSeries(closes, 9)
        val ema21 = emaSeries(closes, 21)
        val ema12 = emaSeries(closes, 12)
        val ema26 = emaSeries(closes, 26)
        val rsi = calculateRsi(closes, RSI_PERIOD)
        if (ema9.isEmpty() || ema21.isEmpty() || ema12.isEmpty() || ema26.isEmpty() || rsi == null) {
            return waitDecision("بيانات غير كافية لحساب المؤشرات", closes.size)
        }

        val macd = ema12.indices.map { index -> ema12[index] - ema26[index] }
        val macdAfterWarmup = macd.drop(25)
        if (macdAfterWarmup.size < 9) {
            return waitDecision("انتظر اكتمال بيانات MACD", closes.size)
        }
        val signalLine = emaSeries(macdAfterWarmup, 9)
        val macdLineNow = macd.last()
        val signalLineNow = signalLine.last()
        val histogram = macdLineNow - signalLineNow

        val emaBullish = ema9.last() > ema21.last()
        val emaBearish = ema9.last() < ema21.last()
        val macdBullish = macdLineNow > signalLineNow && histogram > 0.0 && macdLineNow > 0.0
        val macdBearish = macdLineNow < signalLineNow && histogram < 0.0 && macdLineNow < 0.0

        val signal = when {
            emaBullish && macdBullish && rsi in 52.0..68.0 -> "UP"
            emaBearish && macdBearish && rsi in 32.0..48.0 -> "DOWN"
            else -> "WAIT"
        }

        val reason = when (signal) {
            "UP" -> "توافق صاعد: EMA9 أعلى EMA21 وMACD صاعد وRSI ضمن النطاق"
            "DOWN" -> "توافق هابط: EMA9 أدنى EMA21 وMACD هابط وRSI ضمن النطاق"
            else -> buildString {
                append("لا يوجد توافق كامل بين المؤشرات: ")
                append("RSI ")
                append(String.format(java.util.Locale.US, "%.1f", rsi))
                append("، EMA ")
                append(if (emaBullish) "صاعد" else if (emaBearish) "هابط" else "متقارب")
                append("، MACD ")
                append(if (macdBullish) "صاعد" else if (macdBearish) "هابط" else "غير مؤكد")
            }
        }

        return IndicatorDecision(
            signal = signal,
            rsi = rsi,
            emaTrend = if (emaBullish) "UP" else if (emaBearish) "DOWN" else "FLAT",
            macdTrend = if (macdBullish) "UP" else if (macdBearish) "DOWN" else "FLAT",
            reason = reason,
            closedCandles = closes.size
        )
    }

    fun waitDecision(reason: String, count: Int): IndicatorDecision =
        IndicatorDecision("WAIT", null, "—", "—", reason, count)

    private fun emaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val alpha = 2.0 / (period + 1.0)
        val output = ArrayList<Double>(values.size)
        var current = values.first()
        output.add(current)
        for (index in 1 until values.size) {
            current = values[index] * alpha + current * (1.0 - alpha)
            output.add(current)
        }
        return output
    }

    private fun calculateRsi(values: List<Double>, period: Int): Double? {
        if (values.size <= period) return null
        var gains = 0.0
        var losses = 0.0
        for (index in 1..period) {
            val change = values[index] - values[index - 1]
            if (change >= 0.0) gains += change else losses -= change
        }
        var averageGain = gains / period
        var averageLoss = losses / period

        for (index in (period + 1) until values.size) {
            val change = values[index] - values[index - 1]
            val gain = max(0.0, change)
            val loss = max(0.0, -change)
            averageGain = ((averageGain * (period - 1)) + gain) / period
            averageLoss = ((averageLoss * (period - 1)) + loss) / period
        }

        if (averageLoss == 0.0) return 100.0
        val relativeStrength = averageGain / averageLoss
        return 100.0 - (100.0 / (1.0 + relativeStrength))
    }
}
