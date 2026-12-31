package com.quotexauto.omega

import android.content.Context

data class AtlasStrategyOption(
    val id: String,
    val name: String,
    val category: String,
    val description: String
)

/**
 * The app exposes 105 genuinely separate rule engines:
 * 100 standalone rules from the independent catalogue, plus Alligator,
 * MACD Histogram, Supertrend, Bollinger-only and Moving-Average-only engines.
 * AUTO is a routing mode, not a 106th strategy.
 */
object AtlasStrategyCatalogue {
    const val AUTO_ID = "AUTO"
    const val ENGINE_COUNT = 105

    private val specialistOptions = listOf(
        AtlasStrategyOption("ALLIGATOR", M1AlligatorStrategy.STRATEGY_NAME, "اتجاه",
            "Bill Williams Alligator مستقل؛ لا يستخدم MACD أو Supertrend."),
        AtlasStrategyOption("MACD_HISTOGRAM", MacdHistogramIndependentStrategy.NAME, "زخم",
            "MACD Histogram 12/26/9 مستقل مع قواعده الخاصة."),
        AtlasStrategyOption("SUPERTREND", SupertrendIndependentStrategy.NAME, "اتجاه",
            "Supertrend ATR(10) مستقل مع إعادة اختبار واستئناف."),
        AtlasStrategyOption("BOLLINGER", BollingerBandsOnlyStrategy.NAME, "سوق عرضي",
            "Bollinger Bands فقط؛ لا يستخدم المتوسطات المتحركة."),
        AtlasStrategyOption("MOVING_AVERAGE", MovingAverageOnlyStrategy.NAME, "اتجاه",
            "EMA20/EMA40 فقط؛ لا يحسب Bollinger Bands.")
    )

    private val catalogueOptions: List<AtlasStrategyOption> by lazy {
        IndependentStrategyCatalogue.all().map { engine ->
            AtlasStrategyOption(
                id = engine.id,
                name = engine.name,
                category = when (engine.family) {
                    IndependentStrategyFamily.TREND -> "اتجاه"
                    IndependentStrategyFamily.RANGE -> "سوق عرضي"
                    IndependentStrategyFamily.BREAKOUT -> "اختراق"
                    IndependentStrategyFamily.REVERSAL -> "انعكاس"
                    IndependentStrategyFamily.MOMENTUM -> "زخم"
                },
                description = "محرك مستقل ${engine.id}؛ ${engine.requiredCandles} شمعة مغلقة على الأقل."
            )
        }
    }

    private val options: List<AtlasStrategyOption> by lazy {
        (specialistOptions + catalogueOptions).also { list ->
            require(list.size == ENGINE_COUNT)
            require(list.map { it.id }.distinct().size == ENGINE_COUNT)
            require(list.map { it.name }.distinct().size == ENGINE_COUNT)
        }
    }

    fun all(): List<AtlasStrategyOption> = options
    fun count(): Int = options.size
    fun find(id: String): AtlasStrategyOption? = options.firstOrNull { it.id == id }
    fun byName(name: String): AtlasStrategyOption? = options.firstOrNull { it.name == name }
    fun title(id: String): String = when (id) {
        AUTO_ID -> "AUTO · اختيار استراتيجية واحدة حسب السوق"
        else -> find(id)?.name ?: "استراتيجية غير معروفة"
    }
    fun category(id: String): String = find(id)?.category ?: "تلقائي"
}

object AtlasStrategySelectionStore {
    private const val PREFS = "q_atlas_independent_selection"
    private const val KEY_SELECTED = "selected_strategy_id"

    fun selectedId(context: Context): String {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED, AtlasStrategyCatalogue.AUTO_ID)
            ?: AtlasStrategyCatalogue.AUTO_ID
        return if (raw == AtlasStrategyCatalogue.AUTO_ID || AtlasStrategyCatalogue.find(raw) != null) {
            raw
        } else {
            AtlasStrategyCatalogue.AUTO_ID
        }
    }

    fun select(context: Context, id: String) {
        require(id == AtlasStrategyCatalogue.AUTO_ID || AtlasStrategyCatalogue.find(id) != null) {
            "Unknown independent strategy id: $id"
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED, id)
            .apply()
    }
}

/**
 * Dispatches to one and only one strategy.
 * AUTO classifies the market first, then evaluates only the single selected engine.
 * Other engines are never queried for agreement, votes, or score blending.
 */
object AtlasStrategyRouter {
    const val REQUIRED_CANDLES = 50
    const val MAX_HISTORY_CANDLES = 120
    // Each strategy owns its own technical checks and minimum score; no global score floor exists here.

    fun waitDecision(
        reason: String,
        candleCount: Int = 0,
        selectedId: String = AtlasStrategyCatalogue.AUTO_ID,
        details: String = ""
    ): IndicatorDecision {
        val title = AtlasStrategyCatalogue.title(selectedId)
        return IndicatorDecision(
            signal = "SCAN",
            rsi = null,
            emaTrend = "غير مستخدم كمصوّت",
            macdTrend = "غير محسوم",
            reason = reason,
            closedCandles = candleCount,
            directionBias = "محايد — لا توجد إشارة مكتملة",
            strengthScore = 0,
            instantTrend = "بانتظار شروط $title",
            overallTrend = "محرك مستقل: $title",
            strategyName = title,
            marketRegime = "بانتظار إعداد $title",
            strategyConsensus = details.ifBlank {
                "سيُقيّم محرك واحد فقط: $title؛ لا تصويت أو دمج أو تأكيد متبادل."
            }
        )
    }

    fun evaluate(
        selectedId: String,
        closedCandles: List<VisualCandle>,
        formingCandle: VisualCandle?,
        diagnosticBase: IndicatorDecision,
        context: Context
    ): IndicatorDecision {
        val closed = closedCandles.takeLast(MAX_HISTORY_CANDLES)
        if (closed.size < REQUIRED_CANDLES) {
            return waitDecision(
                "بيانات M1 غير كافية: ${closed.size}/$REQUIRED_CANDLES شمعة مغلقة.",
                closed.size, selectedId
            )
        }
        if (closed.any { !valid(it) } || closed.zipWithNext().any { it.first.x >= it.second.x }) {
            return waitDecision("تم رفض بيانات OHLC غير صالحة أو غير مرتبة.", closed.size, selectedId)
        }
        val trigger = formingCandle ?: return waitDecision(
            "الشمعة الجارية غير متاحة؛ لا تُصدر الاستراتيجية إشارة دون شمعة التفعيل.",
            closed.size, selectedId
        )
        if (!valid(trigger) || trigger.x <= closed.last().x) {
            return waitDecision("الشمعة الجارية غير صالحة أو غير متزامنة مع آخر شمعة مغلقة.", closed.size, selectedId)
        }

        val choice = if (selectedId == AtlasStrategyCatalogue.AUTO_ID) {
            val state = IndependentMarketRegimeClassifier.classify(closed, forming = null)
            val chosenName = state.strategyName ?: return waitDecision(
                "AUTO: حالة السوق ${state.regime.label}؛ لم يظهر إعداد مستقل مكتمل ضمن هذه الحالة. يستمر الفحص دون فرض إشارة.",
                closed.size, selectedId,
                "تصنيف السوق لا يصدر إشارة؛ إنه يختار محركاً واحداً فقط عند وجود إعداد."
            )
            AtlasStrategyCatalogue.byName(chosenName) ?: return waitDecision(
                "AUTO اختار $chosenName لكن لا يوجد محرك مطابق في الكتالوج؛ أُوقف الدخول بدلاً من استبداله بمحرك آخر.",
                closed.size, selectedId
            )
        } else {
            AtlasStrategyCatalogue.find(selectedId)
                ?: return waitDecision("معرّف الاستراتيجية المحددة غير موجود في الكتالوج.", closed.size, selectedId)
        }

        val base = diagnosticBase.copy(closedCandles = closed.size)
        val decision = when (choice.id) {
            "ALLIGATOR" -> M1AlligatorStrategy.evaluate(
                visibleClosedCandles = closed, diagnosticBase = base,
                formingCandle = trigger, minimumScore = 65
            )
            "MACD_HISTOGRAM" -> MacdHistogramIndependentStrategy.evaluate(closed, trigger, base)
            "SUPERTREND" -> SupertrendIndependentStrategy.evaluate(closed, trigger, base)
            "BOLLINGER" -> {
                val pair = PaperSignalJournal.activePair(context)
                val tuning = BollingerMaAdaptiveLearner.tuning(
                    context, BollingerBandsOnlyStrategy.SETUP_KEY, pair
                )
                BollingerBandsOnlyStrategy.evaluate(closed, trigger, tuning, base)
            }
            "MOVING_AVERAGE" -> {
                val pair = PaperSignalJournal.activePair(context)
                val tuning = BollingerMaAdaptiveLearner.tuning(
                    context, MovingAverageOnlyStrategy.SETUP_KEY, pair
                )
                MovingAverageOnlyStrategy.evaluate(closed, trigger, tuning, base)
            }
            else -> {
                val engine = IndependentStrategyCatalogue.byId(choice.id)
                    ?: return waitDecision("تعذر تحميل المحرك المستقل ${choice.name}.", closed.size, selectedId)
                engine.evaluate(closed, trigger, base)
            }
        }

        val modeText = if (selectedId == AtlasStrategyCatalogue.AUTO_ID) {
            "AUTO اختار محركاً واحداً فقط: ${choice.name}؛ "
        } else {
            "اختيار يدوي لمحرك واحد فقط: ${choice.name}؛ "
        }
        return decision.copy(
            strategyName = choice.name,
            strategyConsensus = modeText + "لم تدخل نتائج أي استراتيجية أخرى في الحساب."
        )
    }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= maxOf(c.open, c.close) && c.low <= minOf(c.open, c.close)
}
