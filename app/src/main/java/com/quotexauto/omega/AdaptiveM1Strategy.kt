package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Regime-adaptive M1 router:
 * - reads 50 closed M1 bars
 * - classifies regime from trend, DMI/ADX, volatility and Bollinger width
 * - uses the last 4 closed bars as the four-minute confirmation window
 * - selects one regime-matched strategy and rejects weak/ambiguous setups
 *
 * OHLC values are visual chart coordinates, not broker-supplied prices.
 */
object AdaptiveM1Strategy {
    const val REQUIRED_CANDLES = 50
    const val MIN_SCORE = 82
    const val STRATEGY_NAME = "Adaptive Multi-Strategy M1 Router"

    private const val ATR_PERIOD = 14
    private const val CONTEXT_BARS = 4

    private data class Macd(
        val line: Double,
        val signal: Double,
        val histogram: Double,
        val histogramTwoBarsAgo: Double
    )
    private data class Dmi(val plus: Double, val minus: Double, val adx: Double)
    private data class Bands(val middle: Double, val upper: Double, val lower: Double, val width: Double)
    private data class Candidate(
        val direction: String,
        val score: Int,
        val strategy: String,
        val regime: String,
        val reason: String,
        val trend: Double,
        val momentum: Double,
        val price: Double,
        val rsi: Double,
        val macd: Macd,
        val atrRatio: Double,
        val plusDi: Double,
        val minusDi: Double,
        val support: Double? = null,
        val resistance: Double? = null
    )

    fun waitDecision(
        reason: String,
        candleCount: Int = 0,
        regime: String = "جارٍ تصنيف السوق",
        routerDetails: String = "موجّه الاستراتيجيات ينتظر اكتمال البيانات"
    ): IndicatorDecision = IndicatorDecision(
        signal = "SCAN",
        rsi = null,
        emaTrend = "غير محسوم",
        macdTrend = "غير محسوم",
        reason = reason,
        closedCandles = candleCount,
        directionBias = "محايد — لا توجد إشارة مكتملة",
        strengthScore = 0,
        instantTrend = "بانتظار تأكيد آخر أربع شموع",
        overallTrend = regime,
        strategyName = STRATEGY_NAME,
        marketRegime = regime,
        strategyConsensus = routerDetails
    )

    fun evaluate(
        visibleClosedCandles: List<VisualCandle>,
        formingCandle: VisualCandle? = null,
        diagnosticBase: IndicatorDecision = waitDecision("جارٍ تحليل السوق")
    ): IndicatorDecision {
        val count = visibleClosedCandles.size
        if (count < REQUIRED_CANDLES) {
            return waitDecision(
                "البيانات المرئية غير كافية: " + count + "/50 شمعة M1 مغلقة. وسّع الرسم لإظهار 50 شمعة على الأقل.",
                count,
                "بيانات غير مكتملة",
                "50 شمعة M1 لتصنيف السوق؛ وآخر أربع شموع M1 لتأكيد الإعداد."
            )
        }

        val closedHistory = visibleClosedCandles.takeLast(REQUIRED_CANDLES)
        if (closedHistory.any { !valid(it) } ||
            closedHistory.zipWithNext().any { it.first.x >= it.second.x }
        ) {
            return waitDecision(
                "فشل التحقق من OHLC أو ترتيب الشموع؛ لا يصدر المحرك إشارة من بيانات مشوهة.",
                count,
                "بيانات مرفوضة"
            )
        }
        if (formingCandle != null && (!valid(formingCandle) || formingCandle.x <= closedHistory.last().x)) {
            return waitDecision(
                "الشمعة الحالية غير صالحة أو ترتيبها غير متصل؛ أوقفت إشارة الدقيقة التالية حتى تصحيح قراءة الرسم.",
                count,
                "قراءة الشمعة الحالية مرفوضة"
            )
        }
        // Keep 50 completed candles as the historical sample and append the
        // live candle only as a provisional trigger/context bar. The service
        // still needs 50 closed candles before this engine can run.
        val candles = if (formingCandle != null) closedHistory + formingCandle else closedHistory
        val closes = candles.map { it.close }
        val highs = candles.map { it.high }
        val lows = candles.map { it.low }
        val median = candles.map { (it.high + it.low) / 2.0 }
        val last = candles.lastIndex
        val current = candles[last]
        val context4 = candles.takeLast(CONTEXT_BARS)
        val bullishBars = context4.count { it.close > it.open }
        val bearishBars = context4.count { it.close < it.open }

        val trueRanges = candles.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(
                candle.high - candle.low,
                max(abs(candle.high - candles[index - 1].close), abs(candle.low - candles[index - 1].close))
            )
        }
        val atr = trueRanges.takeLast(ATR_PERIOD).average().coerceAtLeast(1e-8)
        val referenceAtr = trueRanges.dropLast(5).takeLast(30).average().coerceAtLeast(1e-8)
        val atrRatio = atr / referenceAtr
        val atrExpansion = trueRanges.takeLast(5).average() / referenceAtr

        val rsi = calculateRsi(closes, 14)
        val dmi = calculateDmi(candles, ATR_PERIOD)
        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema34 = ema(closes, 34)
        val macd = calculateMacd(closes)
        val bandsSeries = bollingerSeries(closes, 20, 2.0)
        val bands = bandsSeries.last()
        val previousWidths = bandsSeries.dropLast(1).map { it.width }
        val recentWidth = previousWidths.takeLast(5).average()
        val baselineWidth = previousWidths.dropLast(5).takeLast(15).average().coerceAtLeast(1e-8)
        val compressionRatio = recentWidth / baselineWidth
        val squeeze = compressionRatio <= 0.78

        val priorHigh = highs.dropLast(1).takeLast(10).maxOrNull() ?: current.high
        val priorLow = lows.dropLast(1).takeLast(10).minOrNull() ?: current.low
        val breakoutDirection = when {
            current.close > priorHigh && current.close > current.open -> "UP"
            current.close < priorLow && current.close < current.open -> "DOWN"
            else -> null
        }

        val ao = median.indices.map { index ->
            if (index < 33) 0.0 else smaAt(median, index, 5) - smaAt(median, index, 34)
        }
        val aoNow = ao[last]
        val aoTwoBarsAgo = ao[last - 2]

        val jaw = smma(median, 13)
        val teeth = smma(median, 8)
        val lips = smma(median, 5)
        val alligatorUp =
            lips[last] > teeth[last] && teeth[last] > jaw[last] &&
                lips[last] >= lips[last - 3] &&
                teeth[last] >= teeth[last - 3] - atr * 0.03 &&
                jaw[last] >= jaw[last - 3] - atr * 0.03 &&
                (lips[last] - jaw[last]) / atr >= 0.10
        val alligatorDown =
            lips[last] < teeth[last] && teeth[last] < jaw[last] &&
                lips[last] <= lips[last - 3] &&
                teeth[last] <= teeth[last - 3] + atr * 0.03 &&
                jaw[last] <= jaw[last - 3] + atr * 0.03 &&
                (jaw[last] - lips[last]) / atr >= 0.10

        val trendDirection = when {
            dmi.plus > dmi.minus && ema9[last] > ema21[last] && ema21[last] >= ema34[last] -> "UP"
            dmi.minus > dmi.plus && ema9[last] < ema21[last] && ema21[last] <= ema34[last] -> "DOWN"
            else -> null
        }
        val marketRegime = when {
            squeeze && breakoutDirection != null && atrExpansion >= 1.08 -> "انضغاط يتبعه اختراق"
            breakoutDirection != null && atrExpansion >= 1.18 -> "اختراق مع توسع التذبذب"
            dmi.adx >= 23.0 && trendDirection != null ->
                if (trendDirection == "UP") "اتجاه صاعد قوي" else "اتجاه هابط قوي"
            dmi.adx <= 18.0 -> "تذبذب عرضي"
            dmi.adx in 18.0..28.0 && trendDirection != null -> "زخم متوسط"
            else -> "انتقال أو سوق غير واضح"
        }

        val selected = when {
            squeeze && breakoutDirection != null && atrExpansion >= 1.08 ->
                squeezeBreakout(
                    current, bullishBars, bearishBars, breakoutDirection, priorHigh, priorLow,
                    compressionRatio, atrExpansion, atrRatio, atr, rsi, dmi, macd
                )
            breakoutDirection != null && atrExpansion >= 1.18 ->
                donchianBreakout(
                    current, bullishBars, bearishBars, breakoutDirection, priorHigh, priorLow,
                    atrExpansion, atrRatio, atr, rsi, dmi, macd
                )
            dmi.adx >= 23.0 && trendDirection != null ->
                alligatorTrend(
                    candles, bullishBars, bearishBars, trendDirection,
                    jaw, teeth, lips, aoNow, aoTwoBarsAgo, atr, atrRatio, rsi, dmi, macd
                )
            dmi.adx <= 18.0 ->
                bollingerReversal(
                    candles, bands, bullishBars, bearishBars, atrRatio, rsi, dmi, macd
                )
            dmi.adx in 18.0..28.0 && trendDirection != null ->
                emaMomentum(
                    current, bullishBars, bearishBars, trendDirection,
                    ema9, ema21, ema34, atr, atrRatio, rsi, dmi, macd
                )
            else -> null
        }

        if (selected == null) {
            return waitDecision(
                "صُنّف السوق إلى «" + marketRegime + "»، لكن لم يظهر إعداد صالح من الاستراتيجية المناسبة. " +
                    "لن يتم تشغيل استراتيجية غير ملائمة لإجبار إشارة.",
                count,
                marketRegime,
                "المتاح: Alligator Trend | Bollinger Reversal | Donchian Breakout | " +
                    "Squeeze Breakout | EMA/MACD Momentum. آخر 4 شموع: صعود " +
                    bullishBars + "/4، هبوط " + bearishBars + "/4."
            ).copy(
                rsi = rsi,
                emaTrend = trendDirection ?: "متداخل",
                macdTrend = if (macd.histogram >= 0.0) "زخم موجب" else "زخم سالب",
                macdLine = macd.line,
                macdSignal = macd.signal,
                macdHistogram = macd.histogram,
                volatilityRatio = atrRatio
            )
        }

        if (selected.score < MIN_SCORE) {
            return waitDecision(
                selected.reason + " درجة التوافق " + selected.score + "/100 أقل من الحد " + MIN_SCORE + "/100.",
                count,
                selected.regime,
                "اختيرت «" + selected.strategy + "» لأنها ملائمة لنظام السوق، لكن التوافق لم يجتز الحد."
            ).copy(
                rsi = selected.rsi,
                strategyName = "Adaptive · " + selected.strategy,
                emaTrend = selected.direction,
                macdTrend = if (selected.macd.histogram >= 0.0) "زخم موجب" else "زخم سالب",
                macdLine = selected.macd.line,
                macdSignal = selected.macd.signal,
                macdHistogram = selected.macd.histogram,
                volatilityRatio = selected.atrRatio
            )
        }

        val label = if (selected.direction == "UP") "صعود UP" else "هبوط DOWN"
        return diagnosticBase.copy(
            signal = selected.direction,
            rsi = selected.rsi,
            emaTrend = selected.direction,
            macdTrend = if (selected.macd.histogram >= 0.0) "زخم MACD موجب" else "زخم MACD سالب",
            macdLine = selected.macd.line,
            macdSignal = selected.macd.signal,
            macdHistogram = selected.macd.histogram,
            directionBias = label + " — " + selected.regime,
            strengthScore = selected.score,
            instantTrend = if (selected.direction == "UP") "تأكيد شراء من آخر 4 دقائق" else "تأكيد بيع من آخر 4 دقائق",
            overallTrend = selected.regime,
            strategyName = "Adaptive · " + selected.strategy,
            trendFeature = if (selected.direction == "UP") selected.trend else -selected.trend,
            momentumFeature = if (selected.direction == "UP") selected.momentum else -selected.momentum,
            priceActionFeature = if (selected.direction == "UP") selected.price else -selected.price,
            secondaryFeature = 0.0,
            marketRegime = selected.regime,
            supportLevel = selected.support,
            resistanceLevel = selected.resistance,
            supportZoneLow = selected.support,
            supportZoneHigh = selected.support,
            resistanceZoneLow = selected.resistance,
            resistanceZoneHigh = selected.resistance,
            falseBreakout = null,
            strategyConsensus = "المحدد الوحيد: Adaptive · " + selected.strategy +
                " | سياق آخر 4 شموع M1 | تحليل 50 شمعة M1",
            volatilityRatio = selected.atrRatio,
            modelPrediction = null,
            reason = label + " — " + selected.reason +
                " التوافق الفني " + selected.score + "/100؛ ليس احتمال ربح أو ضماناً.",
            closedCandles = count
        )
    }

    private fun alligatorTrend(
        candles: List<VisualCandle>,
        bullishBars: Int,
        bearishBars: Int,
        direction: String,
        jaw: List<Double>,
        teeth: List<Double>,
        lips: List<Double>,
        aoNow: Double,
        aoPrevious: Double,
        atr: Double,
        atrRatio: Double,
        rsi: Double,
        dmi: Dmi,
        macd: Macd
    ): Candidate? {
        val last = candles.lastIndex
        val current = candles.last()
        val up = direction == "UP"
        val ordered = if (up) lips[last] > teeth[last] && teeth[last] > jaw[last]
            else lips[last] < teeth[last] && teeth[last] < jaw[last]
        val aoAligned = if (up) aoNow > 0.0 && aoNow >= aoPrevious * 0.75
            else aoNow < 0.0 && aoNow <= aoPrevious * 0.75
        val diAligned = if (up) dmi.plus > dmi.minus else dmi.minus > dmi.plus
        val pullback = (last - 4 until last).any { index ->
            val center = (lips[index] + teeth[index]) / 2.0
            if (up) candles[index].low <= center + atr * 0.55 &&
                candles[index].low >= jaw[index] - atr * 0.90
            else candles[index].high >= center - atr * 0.55 &&
                candles[index].high <= jaw[index] + atr * 0.90
        }
        val micro = if (up) bullishBars >= 2 && current.close > current.open
            else bearishBars >= 2 && current.close < current.open
        val priorHigh = candles.dropLast(1).takeLast(2).maxOf { it.high }
        val priorLow = candles.dropLast(1).takeLast(2).minOf { it.low }
        val trigger = if (up) current.close > priorHigh else current.close < priorLow
        val rsiAligned = if (up) rsi in 50.0..76.0 else rsi in 24.0..50.0
        if (!ordered || !aoAligned || !diAligned || !pullback || !micro || !trigger || !rsiAligned) return null

        val trendQuality = ((dmi.adx - 18.0) / 22.0).coerceIn(0.65, 1.0)
        val momentumQuality = (abs(aoNow) / atr / 1.4).coerceIn(0.65, 1.0)
        val priceQuality = if (up) current.closePosition() else 1.0 - current.closePosition()
        val score = (
            24.0 * trendQuality + 20.0 * momentumQuality + 18.0 * priceQuality +
                14.0 + 12.0 + 7.0 + 5.0 * (if (atrRatio in 0.50..1.90) 1.0 else 0.0)
            ).toInt().coerceIn(0, 100)
        return Candidate(
            direction, score, "Alligator Trend Continuation",
            if (up) "اتجاه صاعد قوي" else "اتجاه هابط قوي",
            "ترتيب Alligator وAO وDMI متوافقة؛ حدث ارتداد إلى الخطوط ثم تجاوز آخر قمتين/قاعين؛ آخر أربع شموع تؤكد السياق.",
            trendQuality, momentumQuality, priceQuality, rsi, macd, atrRatio, dmi.plus, dmi.minus
        )
    }

    private fun bollingerReversal(
        candles: List<VisualCandle>,
        bands: Bands,
        bullishBars: Int,
        bearishBars: Int,
        atrRatio: Double,
        rsi: Double,
        dmi: Dmi,
        macd: Macd
    ): Candidate? {
        val current = candles.last()
        val range = (current.high - current.low).coerceAtLeast(1e-8)
        val closePos = current.closePosition()
        val lowerWick = (min(current.open, current.close) - current.low).coerceAtLeast(0.0) / range
        val upperWick = (current.high - max(current.open, current.close)).coerceAtLeast(0.0) / range
        val width = (bands.upper - bands.lower).coerceAtLeast(1e-8)
        val context4 = candles.takeLast(4)
        val taggedLower = context4.any { it.low <= bands.lower + width * 0.18 }
        val taggedUpper = context4.any { it.high >= bands.upper - width * 0.18 }
        val stoch = stochastic(candles, 14)
        val priorStoch = stochastic(candles.dropLast(1), 14)

        val up = taggedLower && current.close > bands.lower && current.close > current.open &&
            lowerWick >= 0.28 && closePos >= 0.60 && rsi <= 39.0 &&
            stoch.first > stoch.second && priorStoch.first <= priorStoch.second &&
            stoch.first <= 38.0 && dmi.adx <= 20.0
        val down = taggedUpper && current.close < bands.upper && current.close < current.open &&
            upperWick >= 0.28 && closePos <= 0.40 && rsi >= 61.0 &&
            stoch.first < stoch.second && priorStoch.first >= priorStoch.second &&
            stoch.first >= 62.0 && dmi.adx <= 20.0
        if (!up && !down) return null

        val direction = if (up) "UP" else "DOWN"
        val wick = if (up) lowerWick else upperWick
        val rsiQuality = if (up) ((40.0 - rsi) / 18.0).coerceIn(0.65, 1.0)
            else ((rsi - 60.0) / 18.0).coerceIn(0.65, 1.0)
        val bandQuality = if (up) ((bands.lower + width * 0.18 - current.low) / (width * 0.18)).coerceIn(0.65, 1.0)
            else ((current.high - (bands.upper - width * 0.18)) / (width * 0.18)).coerceIn(0.65, 1.0)
        val priceQuality = if (up) closePos else 1.0 - closePos
        val score = (24.0 * bandQuality + 22.0 * wick + 18.0 * rsiQuality +
            16.0 * priceQuality + 10.0 + 10.0).toInt().coerceIn(0, 100)
        return Candidate(
            direction, score, "Bollinger + RSI/Stochastic Range Reversal", "تذبذب عرضي",
            "لمس Bollinger الخارجي ثم إغلاق عائد للداخل؛ RSI وStochastic وذيل الرفض متوافقة خلال آخر أربع دقائق.",
            bandQuality, rsiQuality, wick, rsi, macd, atrRatio, dmi.plus, dmi.minus,
            support = bands.lower, resistance = bands.upper
        )
    }

    private fun squeezeBreakout(
        current: VisualCandle,
        bullishBars: Int,
        bearishBars: Int,
        direction: String,
        priorHigh: Double,
        priorLow: Double,
        compressionRatio: Double,
        atrExpansion: Double,
        atrRatio: Double,
        atr: Double,
        rsi: Double,
        dmi: Dmi,
        macd: Macd
    ): Candidate? {
        val up = direction == "UP"
        val closePos = current.closePosition()
        val micro = if (up) bullishBars >= 2 && closePos >= 0.68
            else bearishBars >= 2 && closePos <= 0.32
        val momentum = if (up) macd.histogram > 0.0 && rsi in 52.0..78.0
            else macd.histogram < 0.0 && rsi in 22.0..48.0
        val diAligned = if (up) dmi.plus > dmi.minus else dmi.minus > dmi.plus
        val distance = if (up) current.close - priorHigh else priorLow - current.close
        if (!micro || !momentum || !diAligned || distance <= 0.0 || current.bodyRatio() < 0.30) return null
        val compressionQuality = (1.0 - compressionRatio / 0.78).coerceIn(0.70, 1.0)
        val expansionQuality = ((atrExpansion - 1.08) / 0.80).coerceIn(0.65, 1.0)
        val breakoutQuality = (distance / atr / 0.45).coerceIn(0.65, 1.0)
        val priceQuality = if (up) closePos else 1.0 - closePos
        val score = (22.0 * compressionQuality + 22.0 * expansionQuality +
            20.0 * breakoutQuality + 14.0 * priceQuality + 12.0 + 10.0).toInt().coerceIn(0, 100)
        return Candidate(
            direction, score, "Bollinger Squeeze Breakout", "انضغاط يتبعه اختراق",
            "انكماش عرض Bollinger سبق توسع ATR؛ إغلاق خارج قناة العشر شموع مع تأكيد الزخم وDMI وآخر أربع دقائق.",
            compressionQuality, expansionQuality, priceQuality, rsi, macd, atrRatio, dmi.plus, dmi.minus
        )
    }

    private fun donchianBreakout(
        current: VisualCandle,
        bullishBars: Int,
        bearishBars: Int,
        direction: String,
        priorHigh: Double,
        priorLow: Double,
        atrExpansion: Double,
        atrRatio: Double,
        atr: Double,
        rsi: Double,
        dmi: Dmi,
        macd: Macd
    ): Candidate? {
        val up = direction == "UP"
        val closePos = current.closePosition()
        val micro = if (up) bullishBars >= 2 && current.close > current.open && closePos >= 0.66
            else bearishBars >= 2 && current.close < current.open && closePos <= 0.34
        val diAligned = if (up) dmi.plus > dmi.minus else dmi.minus > dmi.plus
        val momentum = if (up) macd.histogram > 0.0 && rsi in 52.0..78.0
            else macd.histogram < 0.0 && rsi in 22.0..48.0
        val distance = if (up) current.close - priorHigh else priorLow - current.close
        if (!micro || !diAligned || !momentum || distance <= 0.0 || current.bodyRatio() < 0.32) return null
        val breakoutQuality = (distance / atr / 0.55).coerceIn(0.65, 1.0)
        val expansionQuality = ((atrExpansion - 1.18) / 0.85).coerceIn(0.65, 1.0)
        val priceQuality = if (up) closePos else 1.0 - closePos
        val score = (25.0 * breakoutQuality + 20.0 * expansionQuality +
            18.0 * priceQuality + 15.0 + 12.0 + 10.0).toInt().coerceIn(0, 100)
        return Candidate(
            direction, score, "Donchian + ATR Expansion Breakout", "اختراق مع توسع التذبذب",
            "إغلاق خارج أعلى/أدنى عشر شموع مع توسع ATR وتأكيد DMI وMACD وسياق الأربع دقائق.",
            breakoutQuality, expansionQuality, priceQuality, rsi, macd, atrRatio, dmi.plus, dmi.minus
        )
    }

    private fun emaMomentum(
        current: VisualCandle,
        bullishBars: Int,
        bearishBars: Int,
        direction: String,
        ema9: List<Double>,
        ema21: List<Double>,
        ema34: List<Double>,
        atr: Double,
        atrRatio: Double,
        rsi: Double,
        dmi: Dmi,
        macd: Macd
    ): Candidate? {
        val last = ema9.lastIndex
        val up = direction == "UP"
        val aligned = if (up) ema9[last] > ema21[last] && ema21[last] >= ema34[last]
            else ema9[last] < ema21[last] && ema21[last] <= ema34[last]
        val slope = if (up) ema9[last] > ema9[last - 3] && ema21[last] >= ema21[last - 3]
            else ema9[last] < ema9[last - 3] && ema21[last] <= ema21[last - 3]
        val macdAligned = if (up) macd.histogram > 0.0 && macd.histogram > macd.histogramTwoBarsAgo
            else macd.histogram < 0.0 && macd.histogram < macd.histogramTwoBarsAgo
        val contextAligned = if (up) bullishBars >= 3 && current.close > current.open
            else bearishBars >= 3 && current.close < current.open
        val rsiAligned = if (up) rsi in 53.0..75.0 else rsi in 25.0..47.0
        if (!aligned || !slope || !macdAligned || !contextAligned || !rsiAligned) return null
        val trendQuality = (abs(ema9[last] - ema21[last]) / atr / 0.55).coerceIn(0.65, 1.0)
        val momentumQuality = (abs(macd.histogram) / atr / 0.45).coerceIn(0.65, 1.0)
        val rsiQuality = if (up) ((rsi - 50.0) / 25.0).coerceIn(0.65, 1.0)
            else ((50.0 - rsi) / 25.0).coerceIn(0.65, 1.0)
        val priceQuality = if (up) current.closePosition() else 1.0 - current.closePosition()
        val score = (24.0 * trendQuality + 24.0 * momentumQuality +
            18.0 * rsiQuality + 16.0 * priceQuality + 10.0 + 8.0).toInt().coerceIn(0, 100)
        return Candidate(
            direction, score, "EMA 9/21/34 + MACD Momentum", "زخم متوسط",
            "ترتيب وميل EMA9/21/34 متوافق مع MACD المتسارع وRSI؛ ثلاثة على الأقل من آخر أربع شموع تؤكد الاتجاه.",
            trendQuality, momentumQuality, priceQuality, rsi, macd, atrRatio, dmi.plus, dmi.minus
        )
    }

    private fun calculateDmi(candles: List<VisualCandle>, period: Int): Dmi {
        val tr = mutableListOf<Double>()
        val plus = mutableListOf<Double>()
        val minus = mutableListOf<Double>()
        for (index in 1 until candles.size) {
            val current = candles[index]
            val previous = candles[index - 1]
            val upMove = current.high - previous.high
            val downMove = previous.low - current.low
            tr.add(max(current.high - current.low,
                max(abs(current.high - previous.close), abs(current.low - previous.close))))
            plus.add(if (upMove > downMove && upMove > 0.0) upMove else 0.0)
            minus.add(if (downMove > upMove && downMove > 0.0) downMove else 0.0)
        }
        val dx = (period - 1 until tr.size).map { end ->
            val start = end - period + 1
            val totalTr = tr.subList(start, end + 1).sum().coerceAtLeast(1e-8)
            val p = 100.0 * plus.subList(start, end + 1).sum() / totalTr
            val m = 100.0 * minus.subList(start, end + 1).sum() / totalTr
            100.0 * abs(p - m) / (p + m).coerceAtLeast(1e-8)
        }
        val start = (tr.size - period).coerceAtLeast(0)
        val lastTr = tr.drop(start).sum().coerceAtLeast(1e-8)
        val plusDi = 100.0 * plus.drop(start).sum() / lastTr
        val minusDi = 100.0 * minus.drop(start).sum() / lastTr
        return Dmi(plusDi, minusDi, dx.takeLast(period).average())
    }

    private fun bollingerSeries(values: List<Double>, period: Int, deviations: Double): List<Bands> {
        val result = MutableList(values.size) { Bands(0.0, 0.0, 0.0, 0.0) }
        for (index in period - 1 until values.size) {
            val slice = values.subList(index - period + 1, index + 1)
            val mean = slice.average()
            val variance = slice.sumOf { (it - mean) * (it - mean) } / period
            val sd = sqrt(variance)
            val upper = mean + deviations * sd
            val lower = mean - deviations * sd
            result[index] = Bands(mean, upper, lower, (upper - lower).coerceAtLeast(1e-8))
        }
        return result
    }

    private fun stochastic(candles: List<VisualCandle>, period: Int): Pair<Double, Double> {
        if (candles.size < period + 2) return 50.0 to 50.0
        fun kAt(end: Int): Double {
            val slice = candles.subList(end - period + 1, end + 1)
            val highest = slice.maxOf { it.high }
            val lowest = slice.minOf { it.low }
            return 100.0 * (candles[end].close - lowest) / (highest - lowest).coerceAtLeast(1e-8)
        }
        val last = candles.lastIndex
        val k = kAt(last)
        val previousK = kAt(last - 1)
        return k to ((k + previousK + kAt(last - 2)) / 3.0)
    }

    private fun calculateRsi(values: List<Double>, period: Int): Double {
        var averageGain = 0.0
        var averageLoss = 0.0
        for (index in 1..period) {
            val change = values[index] - values[index - 1]
            averageGain += max(0.0, change)
            averageLoss += max(0.0, -change)
        }
        averageGain /= period
        averageLoss /= period
        for (index in period + 1 until values.size) {
            val change = values[index] - values[index - 1]
            averageGain = (averageGain * (period - 1) + max(0.0, change)) / period
            averageLoss = (averageLoss * (period - 1) + max(0.0, -change)) / period
        }
        return when {
            averageLoss <= 1e-12 && averageGain <= 1e-12 -> 50.0
            averageLoss <= 1e-12 -> 100.0
            averageGain <= 1e-12 -> 0.0
            else -> 100.0 - 100.0 / (1.0 + averageGain / averageLoss)
        }
    }

    private fun calculateMacd(values: List<Double>): Macd {
        val fast = ema(values, 12)
        val slow = ema(values, 26)
        val line = fast.indices.map { fast[it] - slow[it] }
        val signal = ema(line, 9)
        val histogram = line.indices.map { line[it] - signal[it] }
        return Macd(line.last(), signal.last(), histogram.last(), histogram[histogram.lastIndex - 2])
    }

    private fun smma(values: List<Double>, period: Int): List<Double> {
        val result = MutableList(values.size) { 0.0 }
        var current = values.take(period).average()
        result[period - 1] = current
        for (index in period until values.size) {
            current = (current * (period - 1) + values[index]) / period
            result[index] = current
        }
        return result
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val result = ArrayList<Double>(values.size)
        val alpha = 2.0 / (period + 1.0)
        var current = values.first()
        result.add(current)
        for (index in 1 until values.size) {
            current = values[index] * alpha + current * (1.0 - alpha)
            result.add(current)
        }
        return result
    }

    private fun smaAt(values: List<Double>, endIndex: Int, period: Int): Double =
        values.subList(endIndex - period + 1, endIndex + 1).average()

    private fun valid(candle: VisualCandle): Boolean =
        candle.x >= 0 &&
            candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high > candle.low &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)

    private fun VisualCandle.closePosition(): Double =
        ((close - low) / (high - low).coerceAtLeast(1e-8)).coerceIn(0.0, 1.0)

    private fun VisualCandle.bodyRatio(): Double =
        abs(close - open) / (high - low).coerceAtLeast(1e-8)
}
