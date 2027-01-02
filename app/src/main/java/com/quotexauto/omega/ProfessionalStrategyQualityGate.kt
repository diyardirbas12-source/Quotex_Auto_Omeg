package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class ProfessionalStrategyAssessment(
    val accepted: Boolean,
    val strategyId: String,
    val family: IndependentStrategyFamily?,
    val qualityScore: Int,
    val minimumScore: Int,
    val evidence: List<String>,
    val blockers: List<String>
) {
    val reason: String
        get() = buildString {
            append("فحص احترافي ").append(family?.name ?: "غير معروف")
                .append(": ").append(qualityScore).append("/100؛ ")
            append(if (accepted) "اجتاز ملف هذه الاستراتيجية" else "لم يجتز الملف")
            if (evidence.isNotEmpty()) append("؛ ").append(evidence.joinToString("، "))
            if (blockers.isNotEmpty()) append("؛ أسباب الحجب: ").append(blockers.joinToString("، "))
        }
}

/**
 * Strategy-specific professional setup validation.
 *
 * It evaluates only the candidate emitted by the selected engine. It does not
 * aggregate other strategies, vote on direction, or turn the score into a win
 * probability. Inputs are image-derived OHLC candles, not broker order-flow.
 */
object ProfessionalStrategyQualityGate {
    private const val MIN_HISTORY = 40

    fun familyFor(strategyId: String): IndependentStrategyFamily? {
        IndependentStrategyCatalogue.byId(strategyId)?.let { return it.family }
        return when (strategyId.uppercase()) {
            "ALLIGATOR", "SUPERTREND", "MOVING_AVERAGE" -> IndependentStrategyFamily.TREND
            "MACD_HISTOGRAM" -> IndependentStrategyFamily.MOMENTUM
            "BOLLINGER" -> IndependentStrategyFamily.RANGE
            else -> null
        }
    }

    /** Native engine score floor, calibrated per family and then per engine/pair by the learner. */
    fun baseEngineScore(strategyId: String): Int = when (familyFor(strategyId)) {
        IndependentStrategyFamily.TREND -> 53
        IndependentStrategyFamily.RANGE -> 50
        IndependentStrategyFamily.BREAKOUT -> 51
        IndependentStrategyFamily.REVERSAL -> 50
        IndependentStrategyFamily.MOMENTUM -> 52
        null -> 56
    }

    fun evaluate(
        strategyId: String,
        history: List<VisualCandle>,
        trigger: VisualCandle?,
        candidate: IndicatorDecision
    ): ProfessionalStrategyAssessment {
        val family = familyFor(strategyId)
        if (family == null) return reject(strategyId, null, "لم يُربط المحرك بملف مهني معروف.")
        val option = AtlasStrategyCatalogue.find(strategyId)
            ?: return reject(strategyId, family, "معرّف الاستراتيجية غير موجود في الكتالوج النشط.")
        if (candidate.strategyName.isNotBlank() && candidate.strategyName != option.name) {
            return reject(strategyId, family, "اسم الإشارة لا يطابق هوية الاستراتيجية المختارة.")
        }
        val direction = candidate.signal
        if (direction != "UP" && direction != "DOWN") {
            return reject(strategyId, family, "الاستراتيجية لم تنتج اتجاهًا صالحًا.")
        }
        if (history.size < MIN_HISTORY) {
            return reject(strategyId, family, "يلزم $MIN_HISTORY شمعة M1 مغلقة لفحص البنية.")
        }
        val bars = history.takeLast(120)
        if (bars.any { !valid(it) } || bars.zipWithNext().any { it.first.x >= it.second.x }) {
            return reject(strategyId, family, "بيانات OHLC مغلقة غير صالحة أو غير مرتبة.")
        }
        if (trigger == null || !valid(trigger) || trigger.x <= bars.last().x) {
            return reject(strategyId, family, "الشمعة الجارية غير صالحة أو غير متصلة بالسجل.")
        }

        val ranges = trueRanges(bars)
        val referenceRanges = ranges.dropLast(1)
        val atr = referenceRanges.takeLast(14).average()
        val baselineAtr = referenceRanges.takeLast(40).average()
        if (!atr.isFinite() || !baselineAtr.isFinite() || atr <= 1e-10 || baselineAtr <= 1e-10) {
            return reject(strategyId, family, "تعذر تطبيع البنية باستخدام ATR.")
        }
        val volatilityRatio = atr / baselineAtr
        val closes = bars.map { it.close }
        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema34 = ema(closes, 34)
        val ema21Slope = ema21.last() - ema21[(ema21.lastIndex - 4).coerceAtLeast(0)]
        val emaAligned = if (direction == "UP") {
            ema9.last() > ema21.last() && ema21.last() > ema34.last() && ema21Slope > 0.0
        } else {
            ema9.last() < ema21.last() && ema21.last() < ema34.last() && ema21Slope < 0.0
        }
        val partialTrend = if (direction == "UP") {
            ema9.last() > ema21.last() && ema21Slope > 0.0
        } else {
            ema9.last() < ema21.last() && ema21Slope < 0.0
        }

        val structure = MarketStructure.evaluate(bars)
        val structureAligned = structure.direction == direction ||
            structure.event?.endsWith(direction) == true
        val sweepSupports = if (direction == "UP") {
            structure.sweep?.contains("أسفل") == true
        } else {
            structure.sweep?.contains("أعلى") == true
        }
        val sweepOpposes = if (direction == "UP") {
            structure.sweep?.contains("أعلى") == true
        } else {
            structure.sweep?.contains("أسفل") == true
        }
        val falseBreakoutSupports = if (direction == "UP") {
            structure.falseBreakout?.contains("اختراق هابط") == true
        } else {
            structure.falseBreakout?.contains("اختراق صاعد") == true
        }
        val falseBreakoutOpposes = if (direction == "UP") {
            structure.falseBreakout?.contains("اختراق صاعد") == true
        } else {
            structure.falseBreakout?.contains("اختراق هابط") == true
        }

        val triggerRange = (trigger.high - trigger.low).coerceAtLeast(1e-10)
        val triggerBodyRatio = abs(trigger.close - trigger.open) / triggerRange
        val triggerBodyAtr = abs(trigger.close - trigger.open) / atr
        val closePosition = ((trigger.close - trigger.low) / triggerRange).coerceIn(0.0, 1.0)
        val directionalClose = if (direction == "UP") closePosition else 1.0 - closePosition
        val triggerDirectionMatches = if (direction == "UP") {
            trigger.close > trigger.open
        } else {
            trigger.close < trigger.open
        }
        val triggerSupports = triggerDirectionMatches && directionalClose >= 0.52
        val strongOpposingTrigger = triggerBodyRatio >= 0.64 && when (direction) {
            "UP" -> trigger.close < trigger.open && closePosition <= 0.22
            else -> trigger.close > trigger.open && closePosition >= 0.78
        }
        val lowerWick = (min(trigger.open, trigger.close) - trigger.low) / triggerRange
        val upperWick = (trigger.high - max(trigger.open, trigger.close)) / triggerRange
        val rejection = if (direction == "UP") {
            lowerWick >= 0.26 && closePosition >= 0.54
        } else {
            upperWick >= 0.26 && closePosition <= 0.46
        }

        val relevantZone = if (direction == "UP") structure.demandZone else structure.supplyZone
        val zoneSupports = relevantZone?.let { zone ->
            trigger.low <= zone.high + atr * 0.40 &&
                trigger.high >= zone.low - atr * 0.40
        } == true
        val fvgSupports = if (direction == "UP") structure.fvg == "FVG UP" else structure.fvg == "FVG DOWN"
        val pullbackToMean = bars.takeLast(8).any { candle ->
            candle.low <= ema21.last() + atr * 0.48 &&
                candle.high >= ema21.last() - atr * 0.48
        }

        val dealingRange = bars.takeLast(40)
        val rangeHigh = dealingRange.maxOf { it.high }
        val rangeLow = dealingRange.minOf { it.low }
        val rangePosition = ((trigger.close - rangeLow) / (rangeHigh - rangeLow).coerceAtLeast(1e-10))
            .coerceIn(0.0, 1.0)
        val edgeLocation = if (direction == "UP") rangePosition <= 0.40 else rangePosition >= 0.60
        val movementPath = dealingRange.zipWithNext().sumOf { abs(it.second.close - it.first.close) }
        val efficiency = if (movementPath > 1e-10) {
            abs(dealingRange.last().close - dealingRange.first().close) / movementPath
        } else 0.0
        val rangeMarket = efficiency <= 0.42 || structure.regime.contains("عرضي")

        val recent = bars.takeLast(4)
        val directionalSequenceCount = recent.count {
            if (direction == "UP") it.close > it.open else it.close < it.open
        }
        val directionalSequence = directionalSequenceCount >= 3
        val triggerTrueRange = max(
            triggerRange,
            max(
                abs(trigger.high - bars.last().close),
                abs(trigger.low - bars.last().close)
            )
        )
        val triggerRangeAtr = triggerTrueRange / atr
        val lastClosedRangeAtr = ranges.last() / atr
        val impulse = triggerSupports && triggerBodyRatio >= 0.36 &&
            (triggerBodyAtr >= 0.22 || triggerRangeAtr >= 0.55)

        val priorReference = bars.dropLast(1).takeLast(20)
        val priorHigh = priorReference.maxOf { it.high }
        val priorLow = priorReference.minOf { it.low }
        val lastClosedBreakout = if (direction == "UP") {
            bars.last().close > priorHigh + atr * 0.015
        } else {
            bars.last().close < priorLow - atr * 0.015
        }
        val liveBreakout = if (direction == "UP") {
            trigger.close > priorHigh + atr * 0.015
        } else {
            trigger.close < priorLow - atr * 0.015
        }
        val breakoutConfirmed = lastClosedBreakout || liveBreakout
        val recentAtr = ranges.takeLast(5).average()
        val priorAtr = ranges.dropLast(5).takeLast(20).average().coerceAtLeast(1e-10)
        val compressionRatio = recentAtr / priorAtr
        val compressionRelease = compressionRatio <= 0.92 && impulse

        val obstacleRoom = M1SequenceStructureAnalyzer.roomToNextLiquidityAtr(
            bars, trigger.close, direction, atr
        )
        val extensionAtr = abs(trigger.close - ema21.last()) / atr

        val score = when (family) {
            IndependentStrategyFamily.TREND -> (
                (if (emaAligned) 24 else if (partialTrend) 14 else 0) +
                    (if (structureAligned) 16 else 0) +
                    (if (pullbackToMean) 14 else if (zoneSupports || fvgSupports || edgeLocation) 10 else 0) +
                    (if (triggerSupports) 18 else 0) +
                    (if (directionalClose >= 0.70) 8 else 0) +
                    roomPoints(obstacleRoom) +
                    (if (extensionAtr <= 1.9) 10 else if (extensionAtr <= 2.8) 5 else 0)
                )
            IndependentStrategyFamily.BREAKOUT -> (
                (if (breakoutConfirmed) 27 else 0) +
                    (if (impulse) 20 else 0) +
                    (if (structureAligned) 15 else 0) +
                    (if (compressionRelease) 12 else 0) +
                    (if (triggerSupports) 10 else 0) +
                    roomPoints(obstacleRoom) +
                    (if (volatilityRatio in 0.85..2.2) 8 else 3)
                )
            IndependentStrategyFamily.REVERSAL -> (
                (if (sweepSupports) 30 else 0) +
                    (if (falseBreakoutSupports) 26 else 0) +
                    (if (rejection) 20 else 0) +
                    (if (structure.event?.endsWith(direction) == true) 14 else 0) +
                    (if (edgeLocation) 8 else 0) +
                    (if (zoneSupports) 8 else 0) +
                    (if (triggerSupports) 8 else 0)
                )
            IndependentStrategyFamily.RANGE -> (
                (if (rangeMarket) 20 else 0) +
                    (if (edgeLocation) 24 else 0) +
                    (if (rejection) 18 else 0) +
                    (if (sweepSupports || falseBreakoutSupports) 12 else 0) +
                    (if (zoneSupports || fvgSupports) 14 else 0) +
                    (if (triggerSupports) 12 else 0) +
                    roomPoints(obstacleRoom)
                )
            IndependentStrategyFamily.MOMENTUM -> (
                (if (directionalSequence) 24 else 0) +
                    (if (emaAligned) 20 else if (partialTrend) 12 else 0) +
                    (if (impulse) 18 else 0) +
                    (if (triggerSupports) 16 else 0) +
                    (if (directionalClose >= 0.70) 10 else 0) +
                    roomPoints(obstacleRoom)
                )
        }.coerceIn(0, 100)

        val minimum = when (family) {
            IndependentStrategyFamily.TREND -> 44
            IndependentStrategyFamily.BREAKOUT -> 42
            IndependentStrategyFamily.REVERSAL -> 34
            IndependentStrategyFamily.RANGE -> 38
            IndependentStrategyFamily.MOMENTUM -> 42
        }
        val familyEvidence = when (family) {
            IndependentStrategyFamily.TREND ->
                (emaAligned || partialTrend || structureAligned) &&
                    (triggerSupports || pullbackToMean || zoneSupports || fvgSupports)
            IndependentStrategyFamily.BREAKOUT ->
                breakoutConfirmed || (impulse && (structureAligned || compressionRelease))
            IndependentStrategyFamily.REVERSAL ->
                (sweepSupports || falseBreakoutSupports || (rejection && structureAligned)) &&
                    (triggerSupports || structure.event?.endsWith(direction) == true)
            IndependentStrategyFamily.RANGE ->
                (edgeLocation || zoneSupports || sweepSupports || falseBreakoutSupports) &&
                    (triggerSupports || rejection)
            IndependentStrategyFamily.MOMENTUM ->
                triggerSupports && (directionalSequence || (emaAligned && impulse))
        }

        val blockers = mutableListOf<String>()
        if (strongOpposingTrigger) blockers += "ضغط الشمعة الجارية معاكس وقوي."
        if (falseBreakoutOpposes) blockers += "فشل اختراق حديث يدعم الاتجاه المعاكس."
        if (obstacleRoom != null && obstacleRoom < 0.08) {
            blockers += "السيولة المعاكسة قريبة جدًا (${format(obstacleRoom)} ATR)."
        }
        if (lastClosedRangeAtr >= 2.65) {
            blockers += "الشمعة المغلقة الأخيرة شاذة الحجم (${format(lastClosedRangeAtr)} ATR)."
        }
        if (triggerRangeAtr >= 2.65) {
            blockers += "شمعة التفعيل شاذة الحجم (${format(triggerRangeAtr)} ATR)."
        }
        if (volatilityRatio > 3.80) {
            blockers += "توسع التذبذب المستمر خارج النطاق الطبيعي (${format(volatilityRatio)}× ATR)."
        }
        val extensionLimit = when (family) {
            IndependentStrategyFamily.TREND -> 3.60
            IndependentStrategyFamily.BREAKOUT -> 4.50
            IndependentStrategyFamily.REVERSAL -> 5.00
            IndependentStrategyFamily.RANGE -> 4.50
            IndependentStrategyFamily.MOMENTUM -> 3.80
        }
        if (extensionAtr > extensionLimit) {
            blockers += "الدخول متأخر عن متوسط الحركة بمقدار ${format(extensionAtr)} ATR."
        }

        val evidence = buildList {
            add(if (emaAligned) "ترتيب المتوسطات وميلها متوافقان" else if (partialTrend) "ميل الاتجاه جزئي" else "لا يوجد اصطفاف متوسطات كامل")
            add(if (structureAligned) "بنية BOS/CHoCH تؤيد الاتجاه" else "لا يوجد تأكيد BOS/CHoCH مكتمل")
            add(if (sweepSupports) "سحب سيولة يدعم الإعداد" else if (sweepOpposes) "سحب السيولة الأخير يعاكس الإعداد" else "لا يوجد سحب سيولة داعم")
            add(if (zoneSupports) "السعر داخل/قرب منطقة طلب أو عرض" else if (fvgSupports) "فجوة قيمة عادلة في اتجاه الإعداد" else "لا توجد منطقة سعرية داعمة")
            add(if (edgeLocation) "الموقع مناسب ضمن نطاق الأربعين شمعة" else "السعر ليس عند طرف النطاق")
            add(if (triggerSupports) "شمعة التفعيل في اتجاه الإعداد" else if (rejection) "ظل رفض سعري واضح" else "تأكيد الشمعة محدود")
            add("مساحة السيولة المعاكسة " + (obstacleRoom?.let { format(it) + " ATR" } ?: "غير ظاهرة"))
            add("امتداد EMA21 " + format(extensionAtr) + " ATR")
            add("كفاءة المسار " + format(efficiency) + "؛ نسبة ATR " + format(volatilityRatio))
        }
        val accepted = blockers.isEmpty() && familyEvidence && score >= minimum
        return ProfessionalStrategyAssessment(
            accepted = accepted,
            strategyId = strategyId,
            family = family,
            qualityScore = score,
            minimumScore = minimum,
            evidence = evidence,
            blockers = buildList {
                addAll(blockers)
                if (!familyEvidence) add("شروط ملف الاستراتيجية نفسها غير مكتملة.")
                if (score < minimum) add("درجة الملف أقل من حد هذه العائلة $minimum/100.")
            }
        )
    }

    private fun roomPoints(room: Double?): Int = when {
        room == null -> 5
        room >= 0.45 -> 10
        room >= 0.20 -> 6
        else -> 2
    }

    private fun trueRanges(bars: List<VisualCandle>): List<Double> =
        bars.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(
                candle.high - candle.low,
                max(
                    abs(candle.high - bars[index - 1].close),
                    abs(candle.low - bars[index - 1].close)
                )
            )
        }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(values.size)
        var current = values.first()
        result.add(current)
        for (index in 1 until values.size) {
            current = values[index] * alpha + current * (1.0 - alpha)
            result.add(current)
        }
        return result
    }

    private fun valid(candle: VisualCandle): Boolean =
        candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high > candle.low &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)

    private fun format(value: Double): String =
        String.format(java.util.Locale.US, "%.2f", value)

    private fun reject(
        strategyId: String,
        family: IndependentStrategyFamily?,
        reason: String
    ) = ProfessionalStrategyAssessment(
        accepted = false,
        strategyId = strategyId,
        family = family,
        qualityScore = 0,
        minimumScore = 0,
        evidence = emptyList(),
        blockers = listOf(reason)
    )
}
