package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Final professional-style setup-quality filter.
 *
 * It evaluates the selected strategy only; it never votes between engines or
 * changes the selected direction. Its score is a technical setup score, not a
 * forecast probability or a claim about future profitability.
 */
data class ProfessionalTradeAssessment(
    val accepted: Boolean,
    val setupScore: Int,
    val regime: String,
    val obstacleDistanceAtr: Double?,
    val reasons: List<String>
) {
    val reason: String
        get() = reasons.joinToString("؛ ")
}

object ProfessionalTradeFilter {
    const val REQUIRED_HISTORY = 50
    const val MIN_SETUP_SCORE = 48
    private const val MIN_OBSTACLE_ROOM_ATR = 0.10
    private const val MAX_VOLATILITY_RATIO = 3.10
    private const val MIN_VOLATILITY_RATIO = 0.25

    fun evaluate(
        history: List<VisualCandle>,
        trigger: VisualCandle?,
        candidate: IndicatorDecision
    ): ProfessionalTradeAssessment {
        val direction = candidate.signal
        if (direction !in setOf("UP", "DOWN")) {
            return reject("لا يوجد اتجاه صالح لتقييم الإعداد.")
        }
        if (history.size < REQUIRED_HISTORY) {
            return reject("مرشح الشموع المحترفة يحتاج 50 شمعة M1 مغلقة؛ المتاح ${history.size}.")
        }
        val bars = history.takeLast(120)
        if (!bars.all(::valid) || bars.zipWithNext().any { it.first.x >= it.second.x }) {
            return reject("بنية OHLC أو ترتيب الشموع غير صالح؛ أُلغي التقييم.")
        }
        if (trigger == null || !valid(trigger) || trigger.x <= bars.last().x) {
            return reject("الشمعة الجارية غير صالحة أو غير متصلة بالسجل المغلق.")
        }

        val trueRanges = bars.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(
                candle.high - candle.low,
                max(
                    abs(candle.high - bars[index - 1].close),
                    abs(candle.low - bars[index - 1].close)
                )
            )
        }
        val atr = trueRanges.takeLast(14).average()
        val longAtr = trueRanges.takeLast(50).average()
        if (!atr.isFinite() || !longAtr.isFinite() || atr <= 1e-9 || longAtr <= 1e-9) {
            return reject("ATR غير صالح؛ لا يمكن تقدير التذبذب أو المسافة إلى العائق.")
        }
        val volatilityRatio = atr / longAtr
        val closes = bars.map { it.close }
        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema34 = ema(closes, 34)
        val ema21Slope = ema21.last() - ema21[(ema21.lastIndex - 4).coerceAtLeast(0)]
        val reversalStyle = isReversalStyle(candidate.strategyName)

        val structure = MarketStructure.evaluate(bars)
        val directionalStack = if (direction == "UP") {
            ema9.last() > ema21.last() && ema21.last() > ema34.last() && ema21Slope > 0.0
        } else {
            ema9.last() < ema21.last() && ema21.last() < ema34.last() && ema21Slope < 0.0
        }
        val partialTrend = if (direction == "UP") {
            ema9.last() > ema21.last() && ema21Slope > 0.0
        } else {
            ema9.last() < ema21.last() && ema21Slope < 0.0
        }
        val trendPoints = when {
            directionalStack -> 15
            partialTrend -> 10
            structure.direction == direction -> 7
            else -> 3
        }

        val matchingEvent = structure.event?.endsWith(direction) == true
        val opposingEvent = structure.event != null && !matchingEvent
        val structurePoints = when {
            matchingEvent -> 15
            structure.direction == direction && abs(structure.score) >= 0.25 -> 12
            structure.direction == null -> 8
            opposingEvent && abs(structure.score) >= 0.65 -> 2
            else -> 5
        }

        val sweepSupports = when (direction) {
            "UP" -> structure.sweep?.contains("أسفل") == true
            else -> structure.sweep?.contains("أعلى") == true
        }
        val sweepOpposes = when (direction) {
            "UP" -> structure.sweep?.contains("أعلى") == true
            else -> structure.sweep?.contains("أسفل") == true
        }
        val zoneSupports = if (direction == "UP") {
            structure.demandZone?.let {
                trigger.close >= it.low - atr * 0.35 && trigger.close <= it.high + atr * 0.35
            } == true
        } else {
            structure.supplyZone?.let {
                trigger.close >= it.low - atr * 0.35 && trigger.close <= it.high + atr * 0.35
            } == true
        }
        val fvgSupports = if (direction == "UP") structure.fvg == "FVG UP" else structure.fvg == "FVG DOWN"
        val liquidityPoints = when {
            sweepSupports -> 12
            zoneSupports -> 9
            fvgSupports -> 7
            sweepOpposes -> 1
            else -> 4
        }

        val candleRange = (trigger.high - trigger.low).coerceAtLeast(1e-9)
        val bodyRatio = abs(trigger.close - trigger.open) / candleRange
        val closePosition = ((trigger.close - trigger.low) / candleRange).coerceIn(0.0, 1.0)
        val bullishTrigger = trigger.close > trigger.open
        val bearishTrigger = trigger.close < trigger.open
        val candleSupports = if (direction == "UP") bullishTrigger else bearishTrigger
        val directionalClose = if (direction == "UP") closePosition else 1.0 - closePosition
        val candlePoints = when {
            candleSupports && bodyRatio >= 0.48 && directionalClose >= 0.72 -> 15
            candleSupports && bodyRatio >= 0.28 && directionalClose >= 0.60 -> 12
            candleSupports && directionalClose >= 0.52 -> 8
            candleSupports -> 5
            else -> 2
        }

        val pivotRoom = M1SequenceStructureAnalyzer.roomToNextLiquidityAtr(
            bars, trigger.close, direction, atr
        )
        val poolRoom = if (direction == "UP") {
            structure.liquidityAbove?.distanceAtr
        } else {
            structure.liquidityBelow?.distanceAtr
        }
        val roomCandidates = listOfNotNull(pivotRoom, poolRoom).filter { it.isFinite() && it >= 0.0 }
        val obstacleRoom = roomCandidates.minOrNull()
        val locationPoints = when {
            obstacleRoom == null -> 8
            obstacleRoom >= 0.65 -> 10
            obstacleRoom >= 0.35 -> 7
            obstacleRoom >= MIN_OBSTACLE_ROOM_ATR -> 3
            else -> 0
        }

        val triggerRangeAtr = candleRange / atr
        val extensionAtr = abs(trigger.close - ema21.last()) / atr
        val extensionLimit = if (reversalStyle) 3.40 else 3.05
        val extensionPoints = when {
            extensionAtr <= 0.90 -> 11
            extensionAtr <= 1.35 -> 8
            extensionAtr <= 1.80 -> 5
            extensionAtr <= extensionLimit -> 1
            else -> 0
        }
        val volatilityPoints = when {
            volatilityRatio in 0.65..1.75 -> 10
            volatilityRatio in 0.50..2.20 -> 7
            volatilityRatio in MIN_VOLATILITY_RATIO..MAX_VOLATILITY_RATIO -> 3
            else -> 0
        }

        val hardBlocks = mutableListOf<String>()
        val falseBreakoutOpposes = when (direction) {
            "UP" -> structure.falseBreakout?.contains("اختراق صاعد كاذب") == true
            else -> structure.falseBreakout?.contains("اختراق هابط كاذب") == true
        }
        if (falseBreakoutOpposes) {
            hardBlocks += "آخر شمعة مغلقة سجّلت اختراقًا كاذبًا ضد اتجاه المرشح"
        }
        if (obstacleRoom != null && obstacleRoom < MIN_OBSTACLE_ROOM_ATR) {
            hardBlocks += "المسافة إلى قمة/قاع سيولة معاكس لا تتجاوز ${format(obstacleRoom)} ATR؛ مساحة الحركة غير كافية"
        }
        if (volatilityRatio < MIN_VOLATILITY_RATIO || volatilityRatio > MAX_VOLATILITY_RATIO) {
            hardBlocks += "التذبذب شاذ بالنسبة إلى خطه الأساسي (${format(volatilityRatio)}× ATR)"
        }
        if (triggerRangeAtr > 3.30) {
            hardBlocks += "مدى الشمعة الجارية صادم (${format(triggerRangeAtr)} ATR)؛ خطر مطاردة حركة ممتدة"
        }
        if (extensionAtr > extensionLimit) {
            hardBlocks += "الدخول متأخر عن EMA21 بمسافة ${format(extensionAtr)} ATR"
        }
        val strongOpposingCandle = bodyRatio >= 0.62 && when (direction) {
            "UP" -> bearishTrigger && closePosition <= 0.25
            else -> bullishTrigger && closePosition >= 0.75
        }
        if (strongOpposingCandle) {
            hardBlocks += "الشمعة الجارية تحمل ضغطًا قويًا معاكسًا للاتجاه المرشح"
        }

        // Maximum allocation: 12 + 15 + 15 + 12 + 15 + 10 + 11 + 10 = 100.
        // Twelve baseline points represent a candidate already selected by its own strategy.
        val setupScore = (
            12 + trendPoints + structurePoints + liquidityPoints +
                candlePoints + locationPoints + extensionPoints + volatilityPoints
            ).coerceIn(0, 100)

        val reasons = buildList {
            add("جودة الإعداد ${setupScore}/100 (ليست احتمال ربح)")
            add(if (directionalStack) "ترتيب EMA9/21/34 وميل EMA21 متوافق" else "توافق الاتجاه المتوسط جزئي أو غير مكتمل")
            add(
                when {
                    matchingEvent -> "بنية السعر تؤكد ${structure.event}"
                    structure.direction == direction -> "بنية القمم والقيعان تؤيد الاتجاه"
                    else -> "بنية السعر لا تعطي تأكيد اختراق كامل"
                }
            )
            add(
                when {
                    sweepSupports -> "سحب سيولة مع رفض في اتجاه الإعداد"
                    zoneSupports -> "السعر قريب من منطقة طلب/عرض مناسبة"
                    fvgSupports -> "وجود فجوة قيمة عادلة في اتجاه الإعداد"
                    sweepOpposes -> "سحب السيولة الأخير يعاكس الإعداد"
                    else -> "لا يوجد تأكيد سيولة/منطقة سعرية مكتمل"
                }
            )
            add(
                if (obstacleRoom == null) "لا يظهر عائق سيولة معاكس قريب ضمن النطاق المرئي"
                else "المسافة إلى أقرب عائق معاكس ${format(obstacleRoom)} ATR"
            )
            add("امتداد السعر عن EMA21 = ${format(extensionAtr)} ATR؛ نسبة ATR الحالية/الأساسية = ${format(volatilityRatio)}")
            if (hardBlocks.isNotEmpty()) addAll(hardBlocks)
            if (hardBlocks.isEmpty() && setupScore < MIN_SETUP_SCORE) {
                add("النقاط أقل من حد القبول ${MIN_SETUP_SCORE}/100")
            }
        }
        val accepted = hardBlocks.isEmpty() && setupScore >= MIN_SETUP_SCORE
        return ProfessionalTradeAssessment(
            accepted = accepted,
            setupScore = setupScore,
            regime = structure.regime,
            obstacleDistanceAtr = obstacleRoom,
            reasons = reasons
        )
    }

    private fun isReversalStyle(strategyName: String): Boolean {
        val name = strategyName.lowercase()
        return listOf(
            "false", "reversal", "mean reversion", "bollinger", "rsi",
            "liquidity", "sweep", "support", "resistance", "انعكاس", "ارتداد"
        ).any { token -> name.contains(token) }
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

    private fun reject(reason: String) = ProfessionalTradeAssessment(
        accepted = false,
        setupScore = 0,
        regime = "غير متاح",
        obstacleDistanceAtr = null,
        reasons = listOf(reason)
    )
}
