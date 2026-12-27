package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tanh

data class StrategyResult(
    val signal: String,
    val strategyName: String,
    val reason: String,
    val strengthScore: Int,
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

/**
 * Multi-horizon M1 directional engine.
 *
 * It emits UP or DOWN whenever at least two valid closed candles are available.
 * A short-history mode estimates volatility and directional pressure without
 * pretending that ADX/RSI are fully warmed up. SCAN is reserved for unreadable
 * or internally inconsistent chart data. Scores measure indicator agreement,
 * not win probability.
 */
object StrategyEngine {
    const val SIMPLE_MOMENTUM = "M1 Dual Strategy · Multi-Horizon + Regime Adaptive Price Action"
    const val LEGACY_SIMPLE_MOMENTUM = "M1 Multi-Horizon Confirmation · EMA 9/21/34/50 + DMI + RSI + MACD + Price Action"
    const val MIN_CANDLES = 2
    const val ENTRY_SCORE_FLOOR = 25

    private const val RSI_PERIOD = 14
    private const val ADX_PERIOD = 10
    private const val MAX_EXTENSION_ATR = 2.8

    private data class AdxMetrics(
        val adx: Double?,
        val plusDi: Double,
        val minusDi: Double,
        val averageTrueRange: Double
    )

    fun evaluate(
        closes: List<Double>,
        candles: List<VisualCandle>,
        weights: StrategyWeights = StrategyWeights.DEFAULT,
        pairModel: PairModelSnapshot? = null
    ): StrategyResult {
        if (closes.size < MIN_CANDLES) {
            return wait("يلزم ${MIN_CANDLES} شمعتين مغلقتين قابلتين للقراءة على الأقل؛ المتوفر ${closes.size}.", 0)
        }

        if (candles.size != closes.size ||
            closes.any { !it.isFinite() } ||
            candles.any {
                !it.open.isFinite() || !it.high.isFinite() ||
                    !it.low.isFinite() || !it.close.isFinite() ||
                    it.high <= it.low ||
                    it.high < max(it.open, it.close) ||
                    it.low > min(it.open, it.close)
            } ||
            candles.indices.any { abs(candles[it].close - closes[it]) > 0.001 } ||
            candles.zipWithNext().any { it.first.x >= it.second.x }
        ) {
            return wait("بيانات OHLC المرئية غير متسقة؛ لا يمكن بناء اتجاه موثوق من هذه القراءة.", 0)
        }

        val metrics = calculateAdx(candles, ADX_PERIOD) ?: provisionalDmi(candles)
        val atr = metrics.averageTrueRange.coerceAtLeast(0.0001)
        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema34 = if (closes.size >= 34) ema(closes, 34) else null
        val ema50 = if (closes.size >= 50) ema(closes, 50) else null
        val rsiValues = rsiSeries(closes, RSI_PERIOD)
        val macd = macdHistogram(closes)

        val last = closes.lastIndex
        val current = candles[last]
        val previousIndex = (last - 1).coerceAtLeast(0)
        val roc3Index = (last - 3).coerceAtLeast(0)
        val roc6Index = (last - 6).coerceAtLeast(0)
        val roc12Index = (last - 12).coerceAtLeast(0)
        val rsiPrior = rsiValues[(last - 3).coerceAtLeast(0)]
        val rsiNow = rsiValues[last]
        val emaSlope = ema21[last] - ema21[(last - 4).coerceAtLeast(0)]
        val roc3 = closes[last] - closes[roc3Index]
        val roc6 = closes[last] - closes[roc6Index]
        val roc12 = closes[last] - closes[roc12Index]
        val macdNow = macd[last]
        val macdPrior = macd[previousIndex]
        val diDifference = metrics.plusDi - metrics.minusDi

        // Normalize price-derived indicators by ATR so the score is scale-independent.
        val emaTrendScore = tanh(((ema9[last] - ema21[last]) / atr) * 2.0)
        val slopeScore = tanh((emaSlope / atr) * 1.6)
        val diScore = tanh(diDifference / 28.0)
        val mediumTrendScore = ema34?.let { tanh(((ema21[last] - it[last]) / atr) * 1.2) } ?: 0.0
        val longTrendScore = ema50?.let { tanh(((ema21[last] - it[last]) / atr) * 1.4) } ?: 0.0
        val priceSideScore = tanh(((current.close - ema21[last]) / atr) * 1.4)

        val trendGroup =
            0.31 * emaTrendScore +
            0.20 * slopeScore +
            0.16 * diScore +
            0.10 * mediumTrendScore +
            0.11 * longTrendScore +
            0.12 * priceSideScore

        val rsiLevelScore = ((rsiNow - 50.0) / 26.0).coerceIn(-1.0, 1.0)
        val rsiChangeScore = ((rsiNow - rsiPrior) / 18.0).coerceIn(-1.0, 1.0)
        val roc3Score = tanh((roc3 / atr) * 1.25)
        val roc6Score = tanh((roc6 / atr) * 0.75)
        val roc12Score = tanh((roc12 / atr) * 0.48)
        val macdScore = tanh((macdNow / atr) * 5.0)
        val macdAccelerationScore = tanh(((macdNow - macdPrior) / atr) * 7.0)

        val momentumGroup =
            0.26 * roc3Score +
            0.17 * roc6Score +
            0.13 * roc12Score +
            0.19 * rsiLevelScore +
            0.08 * rsiChangeScore +
            0.12 * macdScore +
            0.05 * macdAccelerationScore

        val candleRange = (current.high - current.low).coerceAtLeast(0.0001)
        val bodyScore = ((current.close - current.open) / candleRange).coerceIn(-1.0, 1.0)
        val closeLocationScore = (
            ((current.close - current.low) / candleRange) * 2.0 - 1.0
        ).coerceIn(-1.0, 1.0)
        val sequenceScore = recentBodySequence(candles)
        val structureScore = swingStructureScore(candles, atr)

        val priceActionGroup =
            0.34 * bodyScore +
            0.22 * closeLocationScore +
            0.20 * sequenceScore +
            0.24 * structureScore

        // Trend and momentum dominate; the final candle cannot independently flip
        // a strong multi-candle trend.
        // The online weights are learned only from matured paper outcomes.
        // Before 25 resolved examples, the deterministic baseline is retained.
        val secondaryVote = RegimeAdaptiveStrategy.evaluate(candles)
        val secondarySigned = when (secondaryVote.direction) {
            "UP" -> secondaryVote.strength
            "DOWN" -> -secondaryVote.strength
            else -> 0.0
        }
        // Independent fourth strategy family: trend, momentum, breakout and
        // support/resistance. The analytics receives only the closed prefix.
        val marketContext = AdvancedMarketAnalytics.evaluate(candles)
        val structure = MarketStructure.evaluate(candles)
        val modelPrediction = pairModel?.let { model ->
            PairMlFeatureExtractor.extract(candles)?.let { PairLearningEngine.predict(it, model) }
        }
        val marketSigned = when (marketContext.fusedDirection) {
            "UP" -> marketContext.fusedStrength
            "DOWN" -> -marketContext.fusedStrength
            else -> 0.0
        }
        val safeWeights = if (StrategyWeightMath.areValid(weights) && weights.isAdaptive) {
            weights
        } else {
            StrategyWeights.DEFAULT
        }
        val coreCombined =
            safeWeights.trend * trendGroup +
            safeWeights.momentum * momentumGroup +
            safeWeights.priceAction * priceActionGroup +
            safeWeights.secondary * secondarySigned
        val fusedCombined = (coreCombined * 0.80 + marketSigned * 0.14 + structure.score * 0.06).coerceIn(-1.0, 1.0)
        val modelSigned = modelPrediction?.let { (it.probabilityUp - it.probabilityDown).coerceIn(-1.0, 1.0) } ?: 0.0
        // Model influence is learned per pair from frozen validation skill and sample
        // maturity; it is never raised merely because the model emits an extreme value.
        val modelBlendWeight = pairModel?.takeIf { modelPrediction != null }?.let { model ->
            val baseline = model.baselineLogLoss.coerceAtLeast(1e-6)
            val validationSkill = ((baseline - model.validationLogLoss) / baseline)
                .coerceIn(0.0, 0.25) / 0.25
            val maturity = (model.trainedSamples / 1200.0).coerceIn(0.0, 1.0)
            (0.08 + validationSkill * 0.12 + maturity * 0.06).coerceIn(0.08, 0.26)
        } ?: 0.0
        val combined = if (modelPrediction != null) {
            (fusedCombined * (1.0 - modelBlendWeight) + modelSigned * modelBlendWeight)
                .coerceIn(-1.0, 1.0)
        } else fusedCombined

        val baseDirection = when {
            combined > 0.015 -> "UP"
            combined < -0.015 -> "DOWN"
            abs(trendGroup) >= abs(momentumGroup) && trendGroup != 0.0 ->
                if (trendGroup > 0.0) "UP" else "DOWN"
            momentumGroup != 0.0 -> if (momentumGroup > 0.0) "UP" else "DOWN"
            priceActionGroup >= 0.0 -> "UP"
            else -> "DOWN"
        }
        val direction = when {
            secondaryVote.direction != null &&
                secondaryVote.strength >= 0.78 &&
                abs(combined) < 0.16 -> secondaryVote.direction
            marketContext.fusedDirection != null &&
                marketContext.fusedStrength >= 0.82 &&
                abs(combined) < 0.13 -> marketContext.fusedDirection
            combined > 0.015 -> "UP"
            combined < -0.015 -> "DOWN"
            else -> baseDirection
        }
        val sign = if (direction == "UP") 1.0 else -1.0
        val alignedGroups = listOf(trendGroup, momentumGroup, priceActionGroup)
            .count { it * sign > 0.04 }
        val groupAgreement = alignedGroups / 3.0
        val directionalStrength = abs(combined).coerceIn(0.0, 1.0)

        val efficiencyStart = (last - 8).coerceAtLeast(0)
        val pathLength = (efficiencyStart + 1..last)
            .sumOf { abs(closes[it] - closes[it - 1]) }
        val efficiency = if (pathLength > 0.0) {
            abs(closes[last] - closes[efficiencyStart]) / pathLength
        } else 0.0

        val extensionRatio = abs(current.close - ema9[last]) / atr
        val trendAligned = trendGroup * sign > 0.08
        val momentumAligned = momentumGroup * sign > 0.06
        val priceActionAligned = priceActionGroup * sign > 0.04
        val adx = metrics.adx
        val compression = efficiency < 0.12 &&
            (adx?.let { it < 16.0 } ?: (abs(trendGroup) < 0.18))
        val rsiExtreme = if (direction == "UP") rsiNow >= 84.0 else rsiNow <= 16.0
        val overextended = extensionRatio > MAX_EXTENSION_ATR
        val opposingGroups = 3 - alignedGroups

        var score = (
            28.0 +
                groupAgreement * 43.0 +
                directionalStrength * 29.0
            ).roundToInt()

        // Reward independent agreement modestly; penalize a strong opposing setup.
        if (secondaryVote.direction == direction) {
            score += (2.0 + secondaryVote.strength * 4.0).roundToInt()
        } else if (secondaryVote.direction != null) {
            score -= (4.0 + secondaryVote.strength * 7.0).roundToInt()
        }
        if (marketContext.fusedDirection == direction) {
            score += (2.0 + marketContext.fusedStrength * 4.0).roundToInt()
        } else if (marketContext.fusedDirection != null) {
            score -= (3.0 + marketContext.fusedStrength * 5.0).roundToInt()
        }
        if (marketContext.falseBreakout != null) score -= 4
        if (modelPrediction != null) {
            val modelAdjustment = (modelBlendWeight * 20.0).roundToInt().coerceIn(1, 6)
            if ((modelPrediction.probabilityUp >= 0.5 && direction == "UP") ||
                (modelPrediction.probabilityDown > 0.5 && direction == "DOWN")) {
                score += modelAdjustment
            } else {
                score -= modelAdjustment
            }
        }

        // Risk penalties affect strength, not the existence of the directional read.
        if (compression) score -= 13
        if (closes.size < 20) score -= 12
        else if (closes.size < 34) score -= 7
        else if (closes.size < 50) score -= 4
        if (rsiExtreme) score -= 9
        if (overextended) score -= 8
        if (extensionRatio > 4.0) score -= 5
        if (opposingGroups >= 2) score -= 6
        if (!trendAligned) score -= 4
        if (!momentumAligned) score -= 3
        score = score.coerceIn(ENTRY_SCORE_FLOOR, 96)

        val strengthLabel = when {
            score >= 86 -> "قوي جدًا"
            score >= 76 -> "قوي"
            score >= 63 -> "متوسط"
            score >= 48 -> "ضعيف"
            else -> "ضعيف جدًا"
        }
        val warnings = mutableListOf<String>()
        if (secondaryVote.direction != null && secondaryVote.direction != direction) {
            warnings.add("الاستراتيجية الثانية تعارض الميل؛ خُفضت درجة التأكيد")
        }
        if (compression) warnings.add("حركة عرضية/ضعيفة")
        if (rsiExtreme) warnings.add("RSI متطرف؛ احتمال إنهاك")
        if (overextended) warnings.add("السعر ممتد عن EMA9")
        if (!trendAligned) warnings.add("الاتجاه العام لا يؤكد الميل بالكامل")
        if (!momentumAligned) warnings.add("الزخم غير متوافق بالكامل")
        if (!priceActionAligned) warnings.add("شمعة السعر الأخيرة لا تقدم تأكيدًا كافيًا")
        if (metrics.adx == null) warnings.add("ADX لم يكتمل بعد؛ استُخدم تقدير DI أولي")
        if (marketContext.falseBreakout != null) warnings.add(marketContext.falseBreakout)
        if (modelPrediction != null) {
            warnings.add("احتمال النموذج الصاعد " + (modelPrediction.probabilityUp * 100).roundToInt() +
                "% والهابط " + (modelPrediction.probabilityDown * 100).roundToInt() +
                "% بعد المعايرة؛ تحقق تاريخي " + (modelPrediction.validationAccuracy * 100).roundToInt() + "%.")
            warnings.add("اتفاق مكونات النموذج " + modelPrediction.modelAgreementPercent + "%؛ " +
                "أوزان الشجرة/التسلسل/TCN " +
                modelPrediction.ensembleWeights.map { (it * 100).roundToInt() }.joinToString("/") + "%.")
            modelPrediction.tcnProbabilityUp?.let {
                warnings.add("احتمال TCN المنفصل للصعود " + (it * 100).roundToInt() + "%.")
            }
            warnings.add("وزن النموذج في القرار الفني " + (modelBlendWeight * 100).roundToInt() + "% وفق نتائج التحقق ونضج العينات.")
        }
        warnings.add("البنية: " + structure.regime + "؛ " + listOfNotNull(structure.event, structure.sweep, structure.falseBreakout, structure.fvg, structure.zone, structure.reversalWarning, structure.repeatedPattern, if (structure.momentumWeak) "ضعف الزخم" else null).joinToString("، "))
        structure.liquidityAbove?.let { warnings.add("سيولة فوق السعر قرب " + String.format(java.util.Locale.US, "%.4f", it.price) + " (" + it.touches + " قمم متقاربة)") }
        structure.liquidityBelow?.let { warnings.add("سيولة أسفل السعر قرب " + String.format(java.util.Locale.US, "%.4f", it.price) + " (" + it.touches + " قيعان متقاربة)") }
        if (marketContext.regime.isNotBlank()) warnings.add("حالة السوق: " + marketContext.regime)
        if (closes.size < 20) warnings.add("العينة قصيرة جدًا؛ خُفضت درجة التأكيد")
        else if (closes.size < 34) warnings.add("عدد الشموع لا يكفي لتأكيد EMA34 وEMA50؛ خُفضت الدرجة")
        else if (closes.size < 50) warnings.add("EMA50 لم يكتمل؛ خُفضت الدرجة")
        val warningText = if (warnings.isEmpty()) {
            "المجموعات الثلاث متوافقة."
        } else {
            warnings.distinct().joinToString("؛ ") + "."
        }
        val adxText = adx?.let { it.roundToInt().toString() } ?: "غير مكتمل"
        val reason =
            "$direction $strengthLabel — توافق الاتجاه ${if (trendAligned) "نعم" else "جزئي"}، " +
                "الزخم ${if (momentumAligned) "نعم" else "جزئي"}، وحركة السعر ${if (priceActionAligned) "نعم" else "جزئي"}؛ " +
                "اتفاق المجموعات $alignedGroups/3، ADX=$adxText، RSI=${rsiNow.roundToInt()}، " +
                "DI+=${metrics.plusDi.roundToInt()} / DI-=${metrics.minusDi.roundToInt()}؛ " +
                secondaryVoteText(secondaryVote, direction) + "؛ " +
                "التوافق الفني $score/100 وليس احتمال ربح. " +
                "توافق الاستراتيجيات المستقلة: " + marketContext.voteSummary + "؛ " +
                "نسبة ATR القصير/المرجعي=" + String.format(java.util.Locale.US, "%.2f", marketContext.volatilityRatio) + "؛ " + warningText

        val trainingText = if (safeWeights.isAdaptive) {
            " • معايرة تلقائية نشطة بعد ${safeWeights.trainedExamples} نتيجة ورقية محسومة"
        } else {
            " • المعايرة التلقائية قيد جمع البيانات (${safeWeights.trainedExamples}/${OnlineStrategyTrainer.MIN_ACTIVE_EXAMPLES})"
        }
        return StrategyResult(
            direction, SIMPLE_MOMENTUM, reason + trainingText, score,
            trendFeature = trendGroup,
            momentumFeature = momentumGroup,
            priceActionFeature = priceActionGroup,
            secondaryFeature = secondarySigned,
            marketRegime = marketContext.regime,
            supportLevel = marketContext.support?.price,
            resistanceLevel = marketContext.resistance?.price,
            supportZoneLow = marketContext.support?.lowerBound,
            supportZoneHigh = marketContext.support?.upperBound,
            resistanceZoneLow = marketContext.resistance?.lowerBound,
            resistanceZoneHigh = marketContext.resistance?.upperBound,
            falseBreakout = marketContext.falseBreakout,
            strategyConsensus = marketContext.voteSummary + " | " + (structure.event ?: structure.regime),
            volatilityRatio = marketContext.volatilityRatio,
            modelPrediction = modelPrediction
        )
    }

    private fun secondaryVoteText(vote: AdaptiveStrategyVote, direction: String): String =
        when {
            vote.direction == direction ->
                "الاستراتيجية الثانية تؤيد $direction عبر ${vote.setup} (نظام ${vote.regime})"
            vote.direction != null ->
                "الاستراتيجية الثانية تعارض $direction عبر ${vote.setup} (نظام ${vote.regime})"
            else ->
                "الاستراتيجية الثانية لم تجد إعدادًا مستقلًا صالحًا (${vote.regime})"
        }

    private fun wait(reason: String, strength: Int) =
        StrategyResult("SCAN", SIMPLE_MOMENTUM, reason, strength.coerceIn(0, ENTRY_SCORE_FLOOR - 1))

    private fun recentBodySequence(bars: List<VisualCandle>): Double {
        val recent = bars.takeLast(4)
        val totalRange = recent.sumOf { (it.high - it.low).coerceAtLeast(0.0001) }
        if (totalRange <= 0.0) return 0.0
        return (recent.sumOf { it.close - it.open } / totalRange).coerceIn(-1.0, 1.0)
    }

    private fun swingStructureScore(bars: List<VisualCandle>, atr: Double): Double {
        if (bars.size < 8) return 0.0
        val prior = bars.subList(bars.size - 8, bars.size - 4)
        val recent = bars.takeLast(4)
        val highShift = (recent.map { it.high }.average() - prior.map { it.high }.average()) / atr
        val lowShift = (recent.map { it.low }.average() - prior.map { it.low }.average()) / atr
        return (tanh(highShift) * 0.5 + tanh(lowShift) * 0.5).coerceIn(-1.0, 1.0)
    }

    private fun calculateAdx(bars: List<VisualCandle>, period: Int): AdxMetrics? {
        if (bars.size < period * 2) return null
        val trueRange = DoubleArray(bars.size)
        val plusDm = DoubleArray(bars.size)
        val minusDm = DoubleArray(bars.size)
        for (index in 1 until bars.size) {
            val previous = bars[index - 1]
            val current = bars[index]
            val upwardMove = current.high - previous.high
            val downwardMove = previous.low - current.low
            trueRange[index] = trueRange(current, previous.close)
            plusDm[index] = if (upwardMove > downwardMove && upwardMove > 0.0) upwardMove else 0.0
            minusDm[index] = if (downwardMove > upwardMove && downwardMove > 0.0) downwardMove else 0.0
        }

        var smoothedTr = (1..period).sumOf { trueRange[it] }
        var smoothedPlus = (1..period).sumOf { plusDm[it] }
        var smoothedMinus = (1..period).sumOf { minusDm[it] }
        val dxValues = mutableListOf<Double>()
        var plusDi = 0.0
        var minusDi = 0.0
        for (candleIndex in period..bars.lastIndex) {
            if (candleIndex > period) {
                smoothedTr = smoothedTr - smoothedTr / period + trueRange[candleIndex]
                smoothedPlus = smoothedPlus - smoothedPlus / period + plusDm[candleIndex]
                smoothedMinus = smoothedMinus - smoothedMinus / period + minusDm[candleIndex]
            }
            plusDi = if (smoothedTr > 0.0) 100.0 * smoothedPlus / smoothedTr else 0.0
            minusDi = if (smoothedTr > 0.0) 100.0 * smoothedMinus / smoothedTr else 0.0
            val diSum = plusDi + minusDi
            dxValues.add(if (diSum > 0.0) 100.0 * abs(plusDi - minusDi) / diSum else 0.0)
        }

        if (dxValues.size < period) return null
        var adxValue = dxValues.take(period).average()
        for (index in period until dxValues.size) {
            adxValue = (adxValue * (period - 1) + dxValues[index]) / period
        }
        return AdxMetrics(adxValue, plusDi, minusDi, smoothedTr / period)
    }

    private fun provisionalDmi(bars: List<VisualCandle>): AdxMetrics {
        val start = (bars.size - 10).coerceAtLeast(1)
        var rangeSum = 0.0
        var upSum = 0.0
        var downSum = 0.0
        var count = 0
        for (index in start..bars.lastIndex) {
            val previous = bars[index - 1]
            val current = bars[index]
            rangeSum += trueRange(current, previous.close)
            val up = current.high - previous.high
            val down = previous.low - current.low
            if (up > down && up > 0.0) upSum += up
            if (down > up && down > 0.0) downSum += down
            count++
        }
        val safeRange = rangeSum.coerceAtLeast(0.0001)
        return AdxMetrics(
            adx = null,
            plusDi = 100.0 * upSum / safeRange,
            minusDi = 100.0 * downSum / safeRange,
            averageTrueRange = (rangeSum / count.coerceAtLeast(1)).coerceAtLeast(0.0001)
        )
    }

    private fun trueRange(current: VisualCandle, previousClose: Double): Double =
        max(
            current.high - current.low,
            max(abs(current.high - previousClose), abs(current.low - previousClose))
        ).coerceAtLeast(0.0001)

    private fun ema(values: List<Double>, period: Int): List<Double> {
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

    private fun rsiSeries(values: List<Double>, period: Int): List<Double> {
        val result = MutableList(values.size) { 50.0 }
        if (values.size <= period) return result
        var averageGain = 0.0
        var averageLoss = 0.0
        for (index in 1..period) {
            val change = values[index] - values[index - 1]
            if (change >= 0.0) averageGain += change else averageLoss -= change
        }
        averageGain /= period
        averageLoss /= period
        result[period] = rsiValue(averageGain, averageLoss)
        for (index in (period + 1) until values.size) {
            val change = values[index] - values[index - 1]
            averageGain = (averageGain * (period - 1) + max(0.0, change)) / period
            averageLoss = (averageLoss * (period - 1) + max(0.0, -change)) / period
            result[index] = rsiValue(averageGain, averageLoss)
        }
        for (index in 0 until period) result[index] = result[period]
        return result
    }

    private fun rsiValue(gain: Double, loss: Double): Double = when {
        loss == 0.0 && gain == 0.0 -> 50.0
        loss == 0.0 -> 100.0
        gain == 0.0 -> 0.0
        else -> 100.0 - 100.0 / (1.0 + gain / loss)
    }

    private fun macdHistogram(values: List<Double>): List<Double> {
        val fast = ema(values, 12)
        val slow = ema(values, 26)
        val line = fast.indices.map { fast[it] - slow[it] }
        val signal = ema(line, 9)
        return line.indices.map { line[it] - signal[it] }
    }
}
