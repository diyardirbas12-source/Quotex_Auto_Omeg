package com.quotexauto.omega

import android.graphics.Bitmap
import kotlin.math.ceil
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

data class FrameDiagnostics(
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val roiLeft: Int = 0,
    val roiTop: Int = 0,
    val roiRight: Int = 0,
    val roiBottom: Int = 0,
    val colorPixels: Int = 0,
    val candidateColumns: Int = 0,
    val candidateGroups: Int = 0,
    val frameNumber: Long = 0L,
    val lastFrameAt: Long = 0L
) {
    fun regionLabel(): String {
        if (frameWidth <= 0 || frameHeight <= 0) return "غير متاح"
        return "x " + roiLeft + "–" + roiRight + " / y " + roiTop + "–" + roiBottom
    }
}

data class VisionAnalysis(
    val detectedCandles: Int,
    val decision: IndicatorDecision,
    val diagnostics: FrameDiagnostics
)

object ChartVisionAnalyzer {
    /**
     * Finds red/green candle-shaped components inside a conservative chart zone.
     * The zone is scaled to the captured frame, then tightened from the distribution
     * of colored pixels. The floating panel and the trade-control strip are below it.
     */
    fun analyze(bitmap: Bitmap): VisionAnalysis {
        val width = bitmap.width
        val height = bitmap.height
        val baseLeft = (width * 0.015f).toInt().coerceAtLeast(0)
        val baseRight = (width * 0.94f).toInt().coerceAtMost(width)
        val baseTop = (height * 0.105f).toInt().coerceAtLeast(0)
        val baseBottom = (height * 0.69f).toInt().coerceAtMost(height)

        fun empty(reason: String, pixels: Int = 0, columns: Int = 0, groups: Int = 0): VisionAnalysis {
            val diagnostics = FrameDiagnostics(
                frameWidth = width,
                frameHeight = height,
                roiLeft = baseLeft,
                roiTop = baseTop,
                roiRight = baseRight,
                roiBottom = baseBottom,
                colorPixels = pixels,
                candidateColumns = columns,
                candidateGroups = groups
            )
            return VisionAnalysis(0, IndicatorEngine.waitDecision(reason, 0), diagnostics)
        }

        if (width < 240 || height < 360 || baseRight - baseLeft < 120 || baseBottom - baseTop < 120) {
            return empty("أبعاد الإطار أصغر من الحد المطلوب للتحليل")
        }

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val scanHeight = baseBottom - baseTop
        val rowHistogram = IntArray(scanHeight)
        var colorPixelCount = 0
        for (y in baseTop until baseBottom) {
            val rowOffset = y * width
            for (x in baseLeft until baseRight) {
                if (candleColorKind(pixels[rowOffset + x]) != 0) {
                    rowHistogram[y - baseTop]++
                    colorPixelCount++
                }
            }
        }

        if (colorPixelCount < 18) {
            return empty(
                "لم تظهر ألوان شموع كافية داخل منطقة الرسم؛ تحقق من اختيار نافذة Quotex في إذن المشاركة",
                colorPixelCount
            )
        }

        // Quantiles reject a few stray colored pixels from labels or controls.
        val qTop = weightedPercentile(rowHistogram, 0.02f)
        val qBottom = weightedPercentile(rowHistogram, 0.98f)
        val verticalPadding = max(5, (height * 0.006f).toInt())
        var roiTop = (baseTop + qTop - verticalPadding).coerceAtLeast(baseTop)
        var roiBottom = (baseTop + qBottom + verticalPadding + 1).coerceAtMost(baseBottom)
        if (roiBottom - roiTop < max(28, (height * 0.025f).toInt())) {
            roiTop = baseTop
            roiBottom = baseBottom
        }

        val roiHeight = roiBottom - roiTop
        val columnCounts = IntArray(baseRight - baseLeft)
        val columnRed = IntArray(baseRight - baseLeft)
        val columnGreen = IntArray(baseRight - baseLeft)

        for (x in baseLeft until baseRight) {
            val relativeX = x - baseLeft
            for (y in roiTop until roiBottom) {
                val kind = candleColorKind(pixels[y * width + x])
                if (kind != 0) {
                    columnCounts[relativeX]++
                    if (kind > 0) columnGreen[relativeX]++ else columnRed[relativeX]++
                }
            }
        }

        val activeColumns = BooleanArray(columnCounts.size) { columnCounts[it] >= 2 }
        val activeColumnCount = activeColumns.count { it }
        val rawGroups = mutableListOf<IntRange>()
        var groupStart = -1
        var lastActive = -1
        for (x in activeColumns.indices) {
            if (activeColumns[x]) {
                if (groupStart < 0) {
                    groupStart = x
                } else if (x - lastActive > 3) {
                    if (lastActive >= groupStart) rawGroups.add(groupStart..lastActive)
                    groupStart = x
                }
                lastActive = x
            }
        }
        if (groupStart >= 0 && lastActive >= groupStart) rawGroups.add(groupStart..lastActive)

        val candles = mutableListOf<VisualCandle>()
        for (group in rawGroups) {
            val groupWidth = group.last - group.first + 1
            if (groupWidth !in 2..18) continue

            var green = 0
            var red = 0
            var minY = roiHeight
            var maxY = -1
            val rowCounts = IntArray(roiHeight)

            for (relativeX in group) {
                val absoluteX = baseLeft + relativeX
                for (relativeY in 0 until roiHeight) {
                    val kind = candleColorKind(pixels[(roiTop + relativeY) * width + absoluteX])
                    if (kind != 0) {
                        rowCounts[relativeY]++
                        if (kind > 0) green++ else red++
                        minY = min(minY, relativeY)
                        maxY = max(maxY, relativeY)
                    }
                }
            }

            val total = green + red
            if (total < 5 || maxY <= minY) continue
            if (maxY - minY > roiHeight * 0.48f) continue
            val dominant = max(green, red)
            if (dominant.toFloat() / total.toFloat() < 0.60f) continue

            // Candle bodies span multiple adjacent columns; single-pixel wicks do not.
            val threshold = max(2, ceil(groupWidth * 0.30).toInt())
            var bestTop = -1
            var bestBottom = -1
            var runTop = -1
            for (y in rowCounts.indices) {
                if (rowCounts[y] >= threshold) {
                    if (runTop < 0) runTop = y
                } else if (runTop >= 0) {
                    if (bestTop < 0 || y - runTop > bestBottom - bestTop + 1) {
                        bestTop = runTop
                        bestBottom = y - 1
                    }
                    runTop = -1
                }
            }
            if (runTop >= 0 && (bestTop < 0 || rowCounts.size - runTop > bestBottom - bestTop + 1)) {
                bestTop = runTop
                bestBottom = rowCounts.lastIndex
            }
            if (bestTop < 0 || bestBottom - bestTop < 1) continue

            val bullish = green > red
            val openY: Double
            val closeY: Double
            if (bullish) {
                openY = (roiTop + bestBottom).toDouble()
                closeY = (roiTop + bestTop).toDouble()
            } else {
                openY = (roiTop + bestTop).toDouble()
                closeY = (roiTop + bestBottom).toDouble()
            }

            candles.add(
                VisualCandle(
                    x = baseLeft + (group.first + group.last) / 2,
                    open = -openY,
                    high = -(roiTop + minY).toDouble(),
                    low = -(roiTop + maxY).toDouble(),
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

        val closed = if (ordered.size > 1) ordered.dropLast(1) else emptyList()
        val decision = IndicatorEngine.evaluate(closed.map { it.close })
        val diagnostics = FrameDiagnostics(
            frameWidth = width,
            frameHeight = height,
            roiLeft = baseLeft,
            roiTop = roiTop,
            roiRight = baseRight,
            roiBottom = roiBottom,
            colorPixels = colorPixelCount,
            candidateColumns = activeColumnCount,
            candidateGroups = rawGroups.size
        )
        return VisionAnalysis(ordered.size, decision, diagnostics)
    }

    private fun weightedPercentile(histogram: IntArray, percentile: Float): Int {
        val total = histogram.sum()
        if (total <= 0) return 0
        val target = (total * percentile).toInt().coerceAtLeast(1)
        var cumulative = 0
        for (index in histogram.indices) {
            cumulative += histogram[index]
            if (cumulative >= target) return index
        }
        return histogram.lastIndex
    }

    /**
     * Quotex themes vary. Use channel dominance and saturation rather than one exact RGB.
     * Neutral grid lines, gray text, blue price tags and yellow controls are rejected.
     */
    internal fun candleColorKind(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val maxChannel = max(r, max(g, b))
        val minChannel = min(r, min(g, b))
        if (maxChannel < 62 || maxChannel - minChannel < 28) return 0

        val green = g >= 65 && g - r >= 18 && g - b >= 14 && g > r * 1.12
        val red = r >= 72 && r - g >= 22 && r - b >= 18 && r > g * 1.16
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
                "تم رصد " + closes.size + " شمعة مغلقة؛ يلزم 40 على الأقل لحساب المؤشرات",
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
            else -> "لا يوجد توافق كامل: RSI " +
                String.format(java.util.Locale.US, "%.1f", rsi) +
                "، EMA " + (if (emaBullish) "صاعد" else if (emaBearish) "هابط" else "متقارب") +
                "، MACD " + (if (macdBullish) "صاعد" else if (macdBearish) "هابط" else "غير مؤكد")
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
