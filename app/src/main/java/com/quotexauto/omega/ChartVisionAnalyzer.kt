package com.quotexauto.omega

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

data class VisualCandle(
    val x: Int,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val bullish: Boolean,
    val pixelWidth: Int = 0,
    val pixelHeight: Int = 0,
    val bodyHeight: Int = 0,
    val colorPurity: Double = 1.0,
    val detectionConfidence: Double = 1.0,
    val trackId: Long = 0L,
    val bodyTopPixel: Int = 0,
    val bodyBottomPixel: Int = 0
)

data class IndicatorDecision(
    val signal: String,
    val rsi: Double?,
    val emaTrend: String,
    val macdTrend: String,
    val reason: String,
    val closedCandles: Int,
    val macdLine: Double? = null,
    val macdSignal: Double? = null,
    val macdHistogram: Double? = null,
    val directionBias: String = "محايد",
    val strengthScore: Int = 0,
    val instantTrend: String = "غير متاح",
    val overallTrend: String = "غير متاح",
    val strategyName: String = "لا توجد استراتيجية نشطة",
    val trendFeature: Double = 0.0,
    val momentumFeature: Double = 0.0,
    val priceActionFeature: Double = 0.0,
    val secondaryFeature: Double = 0.0,
    val marketRegime: String = "غير محدد",
    val supportLevel: Double? = null,
    val resistanceLevel: Double? = null,
    val supportZoneLow: Double? = null,
    val supportZoneHigh: Double? = null,
    val resistanceZoneLow: Double? = null,
    val resistanceZoneHigh: Double? = null,
    val falseBreakout: String? = null,
    val strategyConsensus: String = "غير متاح",
    val volatilityRatio: Double = 1.0,
    val modelPrediction: PairModelPrediction? = null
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
    val lastFrameAt: Long = 0L,
    val analyzedFrameNumber: Long = 0L,
    val acceptedCandles: Int = 0,
    val detectionQuality: Double = 0.0,
    val geometryQuality: Double = 0.0,
    val rejectedCandles: Int = 0,
    val trackingContinuity: Double = 0.0,
    val visualFreezeFrames: Int = 0,
    val chartRegionTopPx: Int = 0,
    val chartRegionBottomPx: Int = 0,
    val paletteLabel: String = "ألوان قياسية",
    val trackedCandles: Int = 0,
    val matchedCandles: Int = 0
) {
    fun regionLabel(): String {
        if (frameWidth <= 0 || frameHeight <= 0) return "غير متاح"
        return "x " + roiLeft + "–" + roiRight + " / y " + roiTop + "–" + roiBottom
    }
}

data class VisionAnalysis(
    val detectedCandles: Int,
    val decision: IndicatorDecision,
    val diagnostics: FrameDiagnostics,
    val closedCloses: List<Double> = emptyList(),
    val closedCandles: List<VisualCandle> = emptyList(),
    // Preview from the forming candle; the service evaluates it 40–30 seconds before
    // the next M1 entry and publishes only after strict multi-frame qualification.
    val preCloseDecision: IndicatorDecision? = null,
    val allCandles: List<VisualCandle> = emptyList()
)

object ChartVisionAnalyzer {
    /**
     * Red/green components are isolated inside a scaled chart region. OHLC coordinates
     * are converted to a 0..100 relative vertical scale, so calculations are independent
     * of the phone's pixel resolution. These are chart-relative values, not broker prices.
     */
    private class Workspace(val width: Int, val height: Int) {
        val pixels = IntArray(width * height)
        val visited = BooleanArray(width * height)
        val queue = IntArray(width * height)
        val activeColumns = BooleanArray(width)
        val rowCounts = IntArray(height)
    }

    private var workspace: Workspace? = null
    private val candleTracker = CandleFrameTracker()

    /**
     * Reads only the chart ROI into reusable buffers. The full screenshot is never
     * copied into a second full-size pixel array. One workspace is reused on the
     * serialized capture worker to reduce garbage collection and memory spikes.
     */
    @Synchronized
    fun analyze(
        bitmap: Bitmap,
        weights: StrategyWeights = StrategyWeights.DEFAULT,
        pairKey: String = "GLOBAL",
        pairModel: PairModelSnapshot? = null
    ): VisionAnalysis {
        val width = bitmap.width
        val height = bitmap.height
        val scanLeft = (width * 0.015f).toInt().coerceAtLeast(0)
        val scanRight = (width * 0.94f).toInt().coerceAtMost(width)
        val scanTop = (height * 0.06f).toInt().coerceAtLeast(0)
        val scanBottom = (height * 0.88f).toInt().coerceAtMost(height)
        val scanWidth = scanRight - scanLeft
        val scanHeight = scanBottom - scanTop

        fun empty(reason: String, pixelCount: Int = 0, columns: Int = 0, groups: Int = 0): VisionAnalysis {
            val diagnostics = FrameDiagnostics(
                frameWidth = width,
                frameHeight = height,
                roiLeft = scanLeft,
                roiTop = scanTop,
                roiRight = scanRight,
                roiBottom = scanBottom,
                colorPixels = pixelCount,
                candidateColumns = columns,
                candidateGroups = groups
            )
            return VisionAnalysis(
                0, IndicatorEngine.waitDecision(reason, 0), diagnostics
            )
        }

        if (width < 240 || height < 360 || scanWidth < 120 || scanHeight < 120) {
            return empty("أبعاد الإطار أصغر من الحد المطلوب للتحليل")
        }

        val ws = workspace?.takeIf { it.width == scanWidth && it.height == scanHeight }
            ?: Workspace(scanWidth, scanHeight).also { workspace = it }
        val regionArea = scanWidth * scanHeight
        java.util.Arrays.fill(ws.visited, false)
        java.util.Arrays.fill(ws.activeColumns, false)
        java.util.Arrays.fill(ws.rowCounts, 0)
        bitmap.getPixels(ws.pixels, 0, scanWidth, scanLeft, scanTop, scanWidth, scanHeight)

        val palette = AdaptiveCandlePalette.estimate(ws.pixels)
        val detectedRegion = ChartRegionDetector.detect(ws.pixels, scanWidth, scanHeight, palette)
        val chartTop = detectedRegion?.top ?: ((height * 0.14f).toInt() - scanTop).coerceIn(0, scanHeight - 1)
        val chartBottom = detectedRegion?.bottomExclusive ?: ((height * 0.69f).toInt() - scanTop).coerceIn(chartTop + 1, scanHeight)
        val chartHeight = (chartBottom - chartTop).coerceAtLeast(1)
        val maxComponentWidth = (scanWidth * 0.035f).toInt().coerceIn(18, 42)
        val minComponentHeight = max(3, (chartHeight * 0.006f).toInt())
        val candles = ArrayList<VisualCandle>(min(160, scanWidth / 3))
        val fragments = ArrayList<ColorFragment>(min(400, scanWidth / 2))
        var colorPixelCount = 0
        var componentCount = 0

        fun relativeValue(y: Double): Double =
            (100.0 - ((y - chartTop).coerceIn(0.0, chartHeight.toDouble()) / chartHeight.toDouble() * 100.0)).coerceIn(0.0, 100.0)

        for (start in (chartTop * scanWidth) until (chartBottom * scanWidth)) {
            if (ws.visited[start]) continue
            if (palette.classify(ws.pixels[start]) == 0) continue

            componentCount++
            var head = 0
            var tail = 0
            ws.queue[tail++] = start
            ws.visited[start] = true

            var minX = scanWidth
            var maxX = -1
            var minY = scanHeight
            var maxY = -1
            var red = 0
            var green = 0
            var componentPixels = 0

            while (head < tail) {
                val point = ws.queue[head++]
                val localX = point % scanWidth
                val localY = point / scanWidth
                val kind = palette.classify(ws.pixels[point])
                if (kind == 0) continue

                componentPixels++
                colorPixelCount++
                ws.activeColumns[localX] = true
                minX = min(minX, localX)
                maxX = max(maxX, localX)
                minY = min(minY, localY)
                maxY = max(maxY, localY)
                ws.rowCounts[localY]++
                if (kind > 0) green++ else red++

                for (dy in -1..1) {
                    val ny = localY + dy
                    if (ny !in chartTop until chartBottom) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = localX + dx
                        if (nx !in 0 until scanWidth) continue
                        val neighbor = ny * scanWidth + nx
                        if (ws.visited[neighbor]) continue
                        if (palette.classify(ws.pixels[neighbor]) != 0) {
                            ws.visited[neighbor] = true
                            ws.queue[tail++] = neighbor
                        }
                    }
                }
            }

            val componentWidth = maxX - minX + 1
            val componentHeight = maxY - minY + 1
            val majorityPixels = max(red, green)
            val componentKind = if (green >= red) 1 else -1
            if (componentWidth <= 3 && componentHeight >= 2 && componentPixels >= 2) {
                fragments.add(ColorFragment(minX, maxX, minY, maxY, componentKind, colorTotalSafe(red, green)))
            }
            val colorTotal = red + green
            val colorPurity = if (colorTotal > 0) majorityPixels.toDouble() / colorTotal else 0.0
            if (componentWidth < 2 || componentWidth > maxComponentWidth || componentHeight < minComponentHeight ||
                componentHeight > chartHeight * 0.64f || componentPixels < max(6, componentWidth)
            ) {
                java.util.Arrays.fill(ws.rowCounts, minY.coerceAtLeast(0), (maxY + 1).coerceAtMost(scanHeight), 0)
                continue
            }
            if (colorPurity < 0.68 || majorityPixels < 5) {
                java.util.Arrays.fill(ws.rowCounts, minY, maxY + 1, 0)
                continue
            }

            val bodyThreshold = max(2, ceil(componentWidth * 0.36).toInt())
            var bestTop = -1
            var bestBottom = -1
            var runTop = -1
            for (y in minY..maxY) {
                if (ws.rowCounts[y] >= bodyThreshold) {
                    if (runTop < 0) runTop = y
                } else if (runTop >= 0) {
                    if (bestTop < 0 || y - runTop > bestBottom - bestTop + 1) {
                        bestTop = runTop
                        bestBottom = y - 1
                    }
                    runTop = -1
                }
            }
            if (runTop >= 0 && (bestTop < 0 || maxY + 1 - runTop > bestBottom - bestTop + 1)) {
                bestTop = runTop
                bestBottom = maxY
            }
            val bodyHeight = if (bestTop >= 0) bestBottom - bestTop + 1 else 0
            java.util.Arrays.fill(ws.rowCounts, minY, maxY + 1, 0)

            if (bestTop < 0 || bodyHeight < 2) continue

            val bullish = green > red
            val openY: Double
            val closeY: Double
            if (bullish) {
                openY = bestBottom.toDouble()
                closeY = bestTop.toDouble()
            } else {
                openY = bestTop.toDouble()
                closeY = bestBottom.toDouble()
            }

            val bodyRatio = (bodyHeight.toDouble() / componentHeight).coerceIn(0.0, 1.0)
            val density = (componentPixels.toDouble() / (componentWidth * componentHeight)).coerceIn(0.0, 1.0)
            val confidence = (0.50 * colorPurity + 0.30 * bodyRatio + 0.20 * density).coerceIn(0.0, 1.0)
            if (confidence < 0.66) continue

            val high = relativeValue(minY.toDouble())
            val low = relativeValue(maxY.toDouble())
            val open = relativeValue(openY)
            val close = relativeValue(closeY)
            if (high <= low || high + 0.01 < max(open, close) || low - 0.01 > min(open, close)) continue

            candles.add(
                VisualCandle(
                    x = scanLeft + (minX + maxX) / 2,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    bullish = bullish,
                    pixelWidth = componentWidth,
                    pixelHeight = componentHeight,
                    bodyHeight = bodyHeight,
                    colorPurity = colorPurity,
                    detectionConfidence = confidence,
                    bodyTopPixel = bestTop,
                    bodyBottomPixel = bestBottom
                )
            )
        }

        // If a wick and a body are split by antialiasing into adjacent components,
        // keep the stronger geometric candidate at that x-position.
        val ordered = candles.sortedBy { it.x }
            .fold(mutableListOf<VisualCandle>()) { acc, candle ->
                val prior = acc.lastOrNull()
                if (prior == null || candle.x - prior.x > 2) {
                    acc.add(candle)
                } else if (candle.detectionConfidence > prior.detectionConfidence) {
                    acc[acc.lastIndex] = candle
                }
                acc
            }

        val mergedWicks = mergeDetachedWicks(ordered, fragments, scanLeft, scanTop, chartTop, chartHeight, maxComponentWidth)
        val validation = CandleGeometryValidator.validate(mergedWicks)
        val tracking = candleTracker.update(validation.candles)
        val tracked = tracking.candles
        val closed = if (tracked.size > 1) tracked.dropLast(1) else emptyList()
        val closeValues = closed.map { it.close }
        val decision = IndicatorEngine.evaluate(closeValues, closed, weights, pairModel)
        val preCloseDecision = if (tracked.size >= StrategyEngine.MIN_CANDLES) {
            IndicatorEngine.evaluate(tracked.map { it.close }, tracked, weights, pairModel)
        } else {
            decision
        }

        val acceptedLeft = tracked.minOfOrNull { it.x } ?: scanLeft
        val acceptedRight = tracked.maxOfOrNull { it.x } ?: scanRight
        val acceptedTop = if (tracked.isEmpty()) scanTop + chartTop else {
            scanTop + chartTop + ((100.0 - tracked.maxOf { it.high }) / 100.0 * chartHeight).toInt()
        }
        val acceptedBottom = if (tracked.isEmpty()) scanTop + chartBottom else {
            scanTop + chartTop + ((100.0 - tracked.minOf { it.low }) / 100.0 * chartHeight).toInt()
        }
        val padX = max(8, (width * 0.01f).toInt())
        val padY = max(6, (height * 0.008f).toInt())
        val diagnostics = FrameDiagnostics(
            frameWidth = width,
            frameHeight = height,
            roiLeft = (acceptedLeft - padX).coerceAtLeast(scanLeft),
            roiTop = (acceptedTop - padY).coerceAtLeast(scanTop),
            roiRight = (acceptedRight + padX).coerceAtMost(scanRight),
            roiBottom = (acceptedBottom + padY).coerceAtMost(scanBottom),
            colorPixels = colorPixelCount,
            candidateColumns = ws.activeColumns.count { it },
            candidateGroups = componentCount,
            acceptedCandles = tracked.size,
            detectionQuality = (
                (tracked.map { it.detectionConfidence }.average().let { if (it.isFinite()) it else 0.0 } * 0.75) +
                    (validation.geometryQuality * 0.25)
                ).coerceIn(0.0, 1.0),
            geometryQuality = validation.geometryQuality,
            rejectedCandles = validation.rejectedCandles,
            trackingContinuity = if (tracked.isEmpty()) 0.0 else if (tracking.matched == 0) 0.5 else
                (tracking.matched.toDouble() / (tracking.matched + tracking.newTracks).coerceAtLeast(1)).coerceIn(0.0, 1.0),
            chartRegionTopPx = scanTop + chartTop,
            chartRegionBottomPx = scanTop + chartBottom,
            paletteLabel = palette.label,
            trackedCandles = tracking.activeTracks,
            matchedCandles = tracking.matched
        )
        val reason = when {
            tracked.isEmpty() && colorPixelCount > 0 ->
                "وُجدت بكسلات حمراء/خضراء، لكن لم تجتز أي مجموعة فحوص شكل الشمعة؛ ارفع وضوح الرسم وأزل المؤشرات المتداخلة."
            tracked.isEmpty() ->
                "لم تُكتشف شموع حمراء/خضراء داخل منطقة الرسم؛ تحقق من ألوان الشموع وموضع الرسم."
            validation.rejectedCandles > 0 ->
                decision.reason + " • فحص هندسة OHLC استبعد " + validation.rejectedCandles +
                    " مجموعة مشوّهة أو متناقضة قبل التحليل."
            else -> decision.reason
        }
        val finalDecision = if (tracked.isEmpty()) IndicatorEngine.waitDecision(reason, 0)
            else if (validation.rejectedCandles > 0) decision.copy(reason = reason) else decision
        return VisionAnalysis(
            detectedCandles = tracked.size,
            decision = finalDecision,
            diagnostics = diagnostics,
            closedCloses = closeValues,
            closedCandles = closed,
            preCloseDecision = preCloseDecision,
            allCandles = tracked
        )
    }

    private data class ColorFragment(
        val minX: Int,
        val maxX: Int,
        val minY: Int,
        val maxY: Int,
        val kind: Int,
        val purity: Double
    )

    private fun colorTotalSafe(red: Int, green: Int): Double =
        max(red, green).toDouble() / (red + green).coerceAtLeast(1)

    private fun mergeDetachedWicks(
        candles: List<VisualCandle>,
        fragments: List<ColorFragment>,
        scanLeft: Int,
        scanTop: Int,
        chartTop: Int,
        chartHeight: Int,
        maxComponentWidth: Int
    ): List<VisualCandle> {
        if (candles.isEmpty() || fragments.isEmpty()) return candles
        val maxGap = max(3, (chartHeight * 0.018f).toInt())
        return candles.map { candle ->
            val bodyTop = candle.bodyTopPixel
            val bodyBottom = candle.bodyBottomPixel
            val candidateWicks = fragments.filter { fragment ->
                val centerX = scanLeft + (fragment.minX + fragment.maxX) / 2
                val width = fragment.maxX - fragment.minX + 1
                val sameAxis = kotlin.math.abs(centerX - candle.x) <= max(3, candle.pixelWidth / 2 + 2)
                val thin = width <= max(3, min(maxComponentWidth / 3, candle.pixelWidth / 2 + 1))
                val above = fragment.maxY < bodyTop && bodyTop - fragment.maxY <= maxGap
                val below = fragment.minY > bodyBottom && fragment.minY - bodyBottom <= maxGap
                sameAxis && thin && fragment.kind == (if (candle.bullish) 1 else -1) &&
                    (above || below) && fragment.purity >= 0.60
            }
            if (candidateWicks.isEmpty()) return@map candle
            val minY = minOf(bodyTop, candidateWicks.minOf { it.minY })
            val maxY = maxOf(bodyBottom, candidateWicks.maxOf { it.maxY })
            val high = 100.0 - ((minY - chartTop).coerceIn(0, chartHeight) / chartHeight.toDouble() * 100.0)
            val low = 100.0 - ((maxY - chartTop).coerceIn(0, chartHeight) / chartHeight.toDouble() * 100.0)
            candle.copy(
                high = max(candle.high, high),
                low = min(candle.low, low),
                pixelHeight = maxY - minY + 1,
                detectionConfidence = (candle.detectionConfidence + 0.035).coerceAtMost(1.0)
            )
        }
    }

    @Synchronized
    fun resetTracking() {
        candleTracker.reset()
    }

    internal fun candleColorKind(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val maxChannel = max(r, max(g, b))
        val minChannel = min(r, min(g, b))
        if (maxChannel < 55 || maxChannel - minChannel < 24) return 0
        val green = g >= 58 && g - r >= 16 && g - b >= 12 && g > r * 1.10
        val red = r >= 65 && r - g >= 18 && r - b >= 12 && r > g * 1.12
        return when {
            green -> 1
            red -> -1
            else -> 0
        }
    }
}

object IndicatorEngine {
    private const val RSI_PERIOD = 14

    fun evaluate(
        closes: List<Double>,
        candles: List<VisualCandle> = emptyList(),
        weights: StrategyWeights = StrategyWeights.DEFAULT,
        pairModel: PairModelSnapshot? = null
    ): IndicatorDecision {
        val safeCloses = closes.filter { it.isFinite() }
        if (safeCloses.size < StrategyEngine.MIN_CANDLES) {
            return waitDecision("يلزم شمعتان مغلقتان على الأقل لتقدير اتجاه تمهيدي؛ المتوفر " + safeCloses.size, safeCloses.size)
        }

        val ema9 = emaSeries(safeCloses, 9)
        val ema12 = emaSeries(safeCloses, 12)
        val ema21 = emaSeries(safeCloses, 21)
        val ema26 = emaSeries(safeCloses, 26)
        val ema50 = if (safeCloses.size >= 50) emaSeries(safeCloses, 50) else emptyList()
        val rsi = calculateRsi(safeCloses, RSI_PERIOD)

        val macdSeries = ema12.indices.map { ema12[it] - ema26[it] }
        val signalSeries = emaSeries(macdSeries, 9)
        val macdLineNow = macdSeries.last()
        val macdSignalNow = signalSeries.last()
        val histogram = macdLineNow - macdSignalNow

        val averageMove = averageAbsoluteMove(safeCloses.takeLast(21)).coerceAtLeast(0.015)
        val instantDelta = safeCloses.last() - safeCloses[(safeCloses.lastIndex - 5).coerceAtLeast(0)]
        val instantScore = (instantDelta / (averageMove * 5.0)).coerceIn(-1.0, 1.0)
        val instantTrend = when {
            instantScore >= 0.18 -> "صاعد"
            instantScore <= -0.18 -> "هابط"
            else -> "عرضي"
        }

        val overallScore = if (ema50.isNotEmpty()) {
            ((ema21.last() - ema50.last()) / (averageMove * 4.0)).coerceIn(-1.0, 1.0)
        } else {
            0.0
        }
        val overallTrend = when {
            ema50.isEmpty() -> "بيانات 50 شمعة مطلوبة"
            overallScore >= 0.10 -> "صاعد"
            overallScore <= -0.10 -> "هابط"
            else -> "عرضي"
        }

        val emaBullish = ema9.last() > ema21.last()
        val emaBearish = ema9.last() < ema21.last()
        val macdBullish = macdLineNow > macdSignalNow && histogram > 0.0
        val macdBearish = macdLineNow < macdSignalNow && histogram < 0.0
        // The single EMA Trend-Pullback engine is the only source of UP/DOWN.
        // RSI, EMA, MACD and ADX are confirmation filters within that one setup.
        // Keep indicator diagnostics available without allowing an entry decision
        // when OHLC candle geometry was not supplied or does not match the close series.
        val strategy = if (candles.size != safeCloses.size) {
            StrategyResult(
                signal = "SCAN",
                strategyName = StrategyEngine.SIMPLE_MOMENTUM,
                reason = "بيانات OHLC غير مكتملة؛ تُعرض قيم RSI وMACD للتشخيص فقط ولا تصدر إشارة دخول.",
                strengthScore = 0
            )
        } else {
            StrategyEngine.evaluate(safeCloses, candles, weights, pairModel)
        }
        val signal = strategy.signal
        val reason = strategy.reason

        return IndicatorDecision(
            signal = signal,
            rsi = rsi,
            emaTrend = if (emaBullish) "UP" else if (emaBearish) "DOWN" else "FLAT",
            macdTrend = if (macdBullish) "UP" else if (macdBearish) "DOWN" else "FLAT",
            reason = reason,
            closedCandles = safeCloses.size,
            macdLine = macdLineNow,
            macdSignal = macdSignalNow,
            macdHistogram = histogram,
            directionBias = when {
                signal == "UP" && strategy.strengthScore >= 80 -> "صاعد — توافق مرتفع نسبيًا"
                signal == "UP" && strategy.strengthScore >= 65 -> "صاعد — توافق متوسط"
                signal == "UP" -> "صاعد — ميل ضعيف، دون تأكيد قوي"
                signal == "DOWN" && strategy.strengthScore >= 80 -> "هابط — توافق مرتفع نسبيًا"
                signal == "DOWN" && strategy.strengthScore >= 65 -> "هابط — توافق متوسط"
                signal == "DOWN" -> "هابط — ميل ضعيف، دون تأكيد قوي"
                emaBullish && overallTrend == "صاعد" -> "صاعد — بيانات الشموع غير كافية"
                emaBearish && overallTrend == "هابط" -> "هابط — بيانات الشموع غير كافية"
                else -> "محايد — بيانات الشموع غير كافية"
            },
            instantTrend = instantTrend,
            overallTrend = overallTrend,
            strategyName = strategy.strategyName,
            strengthScore = strategy.strengthScore,
            trendFeature = strategy.trendFeature,
            momentumFeature = strategy.momentumFeature,
            priceActionFeature = strategy.priceActionFeature,
            secondaryFeature = strategy.secondaryFeature,
            marketRegime = strategy.marketRegime,
            supportLevel = strategy.supportLevel,
            resistanceLevel = strategy.resistanceLevel,
            supportZoneLow = strategy.supportZoneLow,
            supportZoneHigh = strategy.supportZoneHigh,
            resistanceZoneLow = strategy.resistanceZoneLow,
            resistanceZoneHigh = strategy.resistanceZoneHigh,
            falseBreakout = strategy.falseBreakout,
            strategyConsensus = strategy.strategyConsensus,
            volatilityRatio = strategy.volatilityRatio,
            modelPrediction = strategy.modelPrediction
        )
    }

    fun waitDecision(reason: String, count: Int): IndicatorDecision =
        IndicatorDecision(
            "SCAN", null, "—", "—", reason, count,
            strategyName = StrategyEngine.SIMPLE_MOMENTUM
        )

    private fun averageAbsoluteMove(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        return values.zipWithNext().map { abs(it.second - it.first) }.average()
    }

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
            averageGain = ((averageGain * (period - 1)) + max(0.0, change)) / period
            averageLoss = ((averageLoss * (period - 1)) + max(0.0, -change)) / period
        }
        if (averageLoss == 0.0) return 100.0
        val relativeStrength = averageGain / averageLoss
        return 100.0 - (100.0 / (1.0 + relativeStrength))
    }
}
