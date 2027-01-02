package com.quotexauto.omega

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class CandleVisionResult(
    val candles: List<MarketCandle>,
    val reason: String,
    val bodyCandidates: Int = 0
)

data class ChartRegion(
    val leftPercent: Float = 0.12f,
    val topPercent: Float = 0.28f,
    val rightPercent: Float = 0.60f,
    val bottomPercent: Float = 0.89f
) {
    fun normalized(): ChartRegion {
        val left = leftPercent.coerceIn(0f, 0.30f)
        val right = rightPercent.coerceIn(left + 0.40f, 1f)
        val top = topPercent.coerceIn(0.05f, 0.65f)
        val bottom = bottomPercent.coerceIn(top + 0.20f, 0.98f)
        return ChartRegion(left, top, right, bottom)
    }
}

private data class CandleBodyCandidate(
    val color: Int,
    val pixelIndices: List<Int>,
    val minX: Int,
    val maxX: Int,
    val minY: Int,
    val maxY: Int
)

/**
 * Screenshot candle estimator.
 *
 * The detector first builds colour masks, removes thin one-pixel wicks/noise
 * with a 3x3 morphological opening, and labels two-dimensional body components.
 * It no longer derives candles from continuous full-height x-column groups.
 */
object CandleVision {
    fun extract(
        bitmap: Bitmap,
        suppliedRegion: ChartRegion = ChartRegion()
    ): CandleVisionResult {
        if (bitmap.width < 160 || bitmap.height < 160) {
            return CandleVisionResult(emptyList(), "دقة لقطة الشاشة منخفضة جداً.")
        }

        val region = suppliedRegion.normalized()
        val left = (bitmap.width * region.leftPercent).toInt().coerceIn(0, bitmap.width - 1)
        val right = (bitmap.width * region.rightPercent).toInt().coerceIn(left + 1, bitmap.width)
        val top = (bitmap.height * region.topPercent).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (bitmap.height * region.bottomPercent).toInt().coerceIn(top + 1, bitmap.height)
        val width = right - left
        val height = bottom - top

        if (width < 80 || height < 80) {
            return CandleVisionResult(emptyList(), "إطار الرسم ضيق جداً للتحليل؛ وسّع حدود القص.")
        }

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, left, top, width, height)
        return analyzePixels(width, height, pixels)
    }

    /** Pure pixel-array method for deterministic connected-component tests. */
    internal fun analyzePixels(
        width: Int,
        height: Int,
        pixels: IntArray
    ): CandleVisionResult {
        if (width < 80 || height < 80 || pixels.size < width * height) {
            return CandleVisionResult(emptyList(), "مساحة البكسلات غير كافية لتحليل الشموع.")
        }

        val sourceMask = ByteArray(width * height)
        for (index in sourceMask.indices) {
            sourceMask[index] = candleColor(pixels[index]).toByte()
        }

        val openedMask = openBodyMask(width, height, sourceMask)
        val candidates = extractComponents(width, height, openedMask)

        if (candidates.isEmpty()) {
            return CandleVisionResult(
                emptyList(),
                "لم أجد أجسام شموع واضحة داخل حدود القص. تأكد أن الإطار يشمل الشموع فقط وأن تكبير الرسم مناسب.",
                0
            )
        }

        val extracted = ArrayList<Pair<Int, MarketCandle>>(candidates.size)
        for (candidate in candidates) {
            val centerX = candidate.pixelIndices
                .map { it % width }
                .average()
                .roundToInt()
                .coerceIn(0, width - 1)

            val bodyTop = candidate.minY
            val bodyBottom = candidate.maxY
            val wickRadius = max(1, ((candidate.maxX - candidate.minX + 1) / 4))
                .coerceAtMost(2)
            val wickLeft = (centerX - wickRadius).coerceAtLeast(0)
            val wickRight = (centerX + wickRadius).coerceAtMost(width - 1)

            var highY = bodyTop
            var lowY = bodyBottom
            for (y in 0 until height) {
                var hit = false
                for (x in wickLeft..wickRight) {
                    if (sourceMask[y * width + x].toInt() == candidate.color) {
                        hit = true
                        break
                    }
                }
                if (hit) {
                    highY = min(highY, y)
                    lowY = max(lowY, y)
                }
            }

            val bodyHigh = ((height - bodyTop).toDouble() / height * 100.0)
                .coerceIn(0.0, 100.0)
            val bodyLow = ((height - bodyBottom).toDouble() / height * 100.0)
                .coerceIn(0.0, 100.0)
            val high = ((height - highY).toDouble() / height * 100.0)
                .coerceIn(0.0, 100.0)
            val low = ((height - lowY).toDouble() / height * 100.0)
                .coerceIn(0.0, 100.0)

            val bullish = candidate.color > 0
            val open = if (bullish) bodyLow else bodyHigh
            val close = if (bullish) bodyHigh else bodyLow
            val candle = MarketCandle(
                open = open,
                high = max(high, max(open, close)),
                low = min(low, min(open, close)),
                close = close
            )
            if (candle.isValid()) extracted.add(centerX to candle)
        }

        val ordered = ArrayList<Pair<Int, MarketCandle>>()
        for (item in extracted.sortedBy { it.first }) {
            val previous = ordered.lastOrNull()
            if (previous == null || item.first - previous.first > 2) {
                ordered.add(item)
            } else {
                val previousRange = previous.second.high - previous.second.low
                val currentRange = item.second.high - item.second.low
                if (currentRange > previousRange) ordered[ordered.lastIndex] = item
            }
        }

        val count = ordered.size
        val required = FiveStrategyCoordinator.MIN_CANDLES + 1
        val reason = when {
            count == 0 ->
                "لم تُستخرج شموع صالحة بعد تنقية أجسام الشموع."
            count < required ->
                "اكتُشفت " + count + " شمعة فقط بعد تنقية الأجسام؛ المطلوب " + required +
                    " (30 مغلقة + الحالية). كبّر الرسم أو وسّع مساحة الشموع."
            else ->
                "اكتُشفت " + count + " شمعة؛ " + (count - 1) +
                    " مكتملة وواحدة قيد التكوين استُبعدت من القرار."
        }

        return CandleVisionResult(
            candles = ordered.map { it.second },
            reason = reason,
            bodyCandidates = candidates.size
        )
    }

    /**
     * Morphological opening by a 3x3 structuring element. Thin vertical wicks
     * are removed for body detection, then the eroded body is expanded only
     * through pixels of the same original colour.
     */
    private fun openBodyMask(
        width: Int,
        height: Int,
        source: ByteArray
    ): ByteArray {
        val eroded = ByteArray(source.size)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val index = y * width + x
                val color = source[index].toInt()
                if (color == 0) continue
                var allSame = true
                loop@ for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (source[(y + dy) * width + x + dx].toInt() != color) {
                            allSame = false
                            break@loop
                        }
                    }
                }
                if (allSame) eroded[index] = color.toByte()
            }
        }

        val opened = ByteArray(source.size)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val index = y * width + x
                val color = eroded[index].toInt()
                if (color == 0) continue
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val target = (y + dy) * width + x + dx
                        if (source[target].toInt() == color) opened[target] = color.toByte()
                    }
                }
            }
        }
        return opened
    }

    private fun extractComponents(
        width: Int,
        height: Int,
        mask: ByteArray
    ): List<CandleBodyCandidate> {
        val visited = BooleanArray(mask.size)
        val stack = IntArray(mask.size)
        val result = ArrayList<CandleBodyCandidate>()
        val minimumArea = 12
        val maximumBodyWidth = 18
        val minimumBodyHeight = 4
        val maximumBodyHeight = min(height, 180)

        for (seed in mask.indices) {
            val color = mask[seed].toInt()
            if (color == 0 || visited[seed]) continue

            var stackSize = 0
            stack[stackSize++] = seed
            visited[seed] = true
            val points = ArrayList<Int>()
            var minX = width
            var maxX = -1
            var minY = height
            var maxY = -1

            while (stackSize > 0) {
                val index = stack[--stackSize]
                points.add(index)
                val x = index % width
                val y = index / width
                minX = min(minX, x)
                maxX = max(maxX, x)
                minY = min(minY, y)
                maxY = max(maxY, y)

                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until width || ny !in 0 until height) continue
                        val next = ny * width + nx
                        if (!visited[next] && mask[next].toInt() == color) {
                            visited[next] = true
                            stack[stackSize++] = next
                        }
                    }
                }
            }

            val boxWidth = maxX - minX + 1
            val boxHeight = maxY - minY + 1
            if (points.size < minimumArea ||
                boxWidth !in 3..maximumBodyWidth ||
                boxHeight !in minimumBodyHeight..maximumBodyHeight
            ) continue

            result.add(
                CandleBodyCandidate(
                    color = color,
                    pixelIndices = points,
                    minX = minX,
                    maxX = maxX,
                    minY = minY,
                    maxY = maxY
                )
            )
        }
        // A horizontal price line or crosshair may cover pixels through a
        // candle body and split it into upper/lower components. Rejoin only
        // same-colour fragments with near-identical X-centres and a small gap.
        val merged = ArrayList<CandleBodyCandidate>()
        for (candidate in result.sortedBy { it.pixelIndices.map { index -> index % width }.average() }) {
            val centerX = candidate.pixelIndices.map { it % width }.average()
            val mergeIndex = merged.indexOfLast { previous ->
                val previousCenter = previous.pixelIndices.map { it % width }.average()
                val verticalGap = max(
                    0,
                    max(previous.minY, candidate.minY) - min(previous.maxY, candidate.maxY) - 1
                )
                previous.color == candidate.color &&
                    abs(previousCenter - centerX) <= 2.5 &&
                    verticalGap <= 8 &&
                    candidate.minX <= previous.maxX + 1 &&
                    candidate.maxX >= previous.minX - 1
            }
            if (mergeIndex >= 0) {
                val previous = merged[mergeIndex]
                merged[mergeIndex] = CandleBodyCandidate(
                    color = previous.color,
                    pixelIndices = previous.pixelIndices + candidate.pixelIndices,
                    minX = min(previous.minX, candidate.minX),
                    maxX = max(previous.maxX, candidate.maxX),
                    minY = min(previous.minY, candidate.minY),
                    maxY = max(previous.maxY, candidate.maxY)
                )
            } else {
                merged.add(candidate)
            }
        }
        return merged
    }

    private fun candleColor(pixel: Int): Int {
        val red = (pixel shr 16) and 0xFF
        val green = (pixel shr 8) and 0xFF
        val blue = pixel and 0xFF
        val isGreen = green >= 60 && green - red >= 16 && green - blue >= 8
        val isRed = red >= 60 && red - green >= 16 && red - blue >= 12
        return when {
            isGreen -> 1
            isRed -> -1
            else -> 0
        }
    }
}
