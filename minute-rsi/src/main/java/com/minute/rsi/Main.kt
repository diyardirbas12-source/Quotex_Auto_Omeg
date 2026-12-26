package com.minute.rsi

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class Main : Activity() {
    private val worker = Executors.newSingleThreadExecutor()

    @Volatile private var dailyQuotaText = "الحصة اليومية: لم يتم جلب بيانات بعد"

    private lateinit var apiKey: EditText
    private lateinit var symbol: EditText
    private lateinit var fetchButton: Button
    private lateinit var backtestButton: Button
    private lateinit var status: TextView
    private lateinit var signal: TextView
    private lateinit var reason: TextView
    private lateinit var metrics: TextView
    private lateinit var levels: TextView
    private lateinit var feedInfo: TextView
    private lateinit var liveInfo: TextView
    private lateinit var quotaInfo: TextView
    private lateinit var backtestInfo: TextView

    private val page = Color.rgb(7, 13, 24)
    private val panel = Color.rgb(16, 27, 44)
    private val border = Color.rgb(39, 58, 82)
    private val white = Color.rgb(237, 244, 252)
    private val muted = Color.rgb(151, 169, 193)
    private val blue = Color.rgb(74, 173, 255)
    private val green = Color.rgb(48, 211, 160)
    private val red = Color.rgb(255, 105, 119)
    private val amber = Color.rgb(255, 195, 92)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(11, 25, 42), page, Color.rgb(5, 10, 19))
            )
            isFillViewport = true
            clipToPadding = false
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(22), dp(18), dp(30))
        }
        scroll.addView(root)
        setContentView(scroll)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val titleBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        addText(titleBlock, "MINUTE RSI", 24f, white, true, 2)
        addText(titleBlock, "محلل شموع Quotex — إطار الدقيقة", 13f, muted, false, 0)
        header.addView(titleBlock, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val freeBadge = TextView(this).apply {
            text = "مجاني"
            textSize = 12f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(green)
            gravity = Gravity.CENTER
            background = rounded(Color.rgb(15, 56, 47), Color.rgb(35, 112, 91), 30)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        header.addView(freeBadge)
        root.addView(header)
        addGap(root, 9)
        addText(root, "تحليل محلي بعد إغلاق الشمعة، دون تنفيذ صفقات أو الاتصال بحساب الوسيط.", 12f, amber, false, 15)

        val connection = card("مصدر بيانات مجاني")
        root.addView(connection)
        addText(
            connection,
            "المصدر: OTCFeed المستقل. لا يوجد API رسمي عام من Quotex. لا تدخل كلمة مرور Quotex أو بيانات الجلسة.",
            12f, muted, false, 9
        )

        apiKey = EditText(this).apply {
            hint = "مفتاح OTCFeed المجاني (يبدأ بـ otcf_)"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
            isSaveEnabled = false
            background = rounded(Color.rgb(9, 18, 31), border, 15)
            setPadding(dp(15), dp(13), dp(15), dp(13))
        }
        connection.addView(apiKey, matchWrap())
        addGap(connection, 8)

        val keyButton = actionButton("إنشاء مفتاح مجاني — دون بطاقة", blue)
        connection.addView(keyButton, matchWrap())
        keyButton.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://otcfeed.com/signup")))
        }
        addGap(connection, 10)

        symbol = EditText(this).apply {
            setText("EURUSD_otc")
            hint = "رمز زوج Quotex مثل EURUSD_otc"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 15f
            isSingleLine = true
            background = rounded(Color.rgb(9, 18, 31), border, 15)
            setPadding(dp(15), dp(13), dp(15), dp(13))
        }
        connection.addView(symbol, matchWrap())
        addGap(connection, 10)

        fetchButton = actionButton("تحديث الشموع وتحليل آخر إغلاق", green)
        connection.addView(fetchButton, matchWrap())
        fetchButton.setOnClickListener { fetchAndAnalyze() }

        addText(
            connection,
            "حدود الخطة المجانية: 5 أزواج مختلفة يومياً، 50 طلباً يومياً، وسجل حتى 3 أيام. لا يوجد بث لحظي مستمر في الخطة المجانية؛ التحديث يتم عند الضغط فقط.",
            11f, amber, false, 0
        )

        val signalCard = card("قرار التحليل")
        root.addView(signalCard)
        signal = addText(signalCard, "WAIT  |  بانتظار البيانات", 27f, amber, true, 5)
        reason = addText(
            signalCard,
            "لا يصدر الاتجاه إلا بعد إغلاق شمعة الدقيقة واجتياز فحوص جودة البيانات.",
            13f, muted, false, 0
        )

        val metricsCard = card("المؤشرات الفنية")
        root.addView(metricsCard)
        metrics = addText(
            metricsCard,
            "RSI 14: —\nEMA 9: —\nEMA 21: —\nMACD Histogram: —\nATR 14: —",
            14f, white, false, 0
        )

        val levelsCard = card("مستويات السوق")
        root.addView(levelsCard)
        levels = addText(
            levelsCard,
            "الدعم: —\nالمقاومة: —\nآخر إغلاق: —",
            14f, white, false, 0
        )

        val feedCard = card("حداثة البيانات والحصة المجانية")
        root.addView(feedCard)
        status = addText(feedCard, "الحالة: لم يتم الاتصال بعد.", 13f, muted, false, 5)
        liveInfo = addText(feedCard, "حداثة آخر شمعة مغلقة: —", 12f, muted, false, 5)
        feedInfo = addText(feedCard, "الشموع المغلقة المستخدمة: —", 12f, muted, false, 5)
        quotaInfo = addText(feedCard, dailyQuotaText, 12f, blue, true, 0)

        val backtestCard = card("الاختبار التاريخي — 650 فرصة")
        root.addView(backtestCard)
        addText(
            backtestCard,
            "يستخدم سجل الثلاثة أيام المتاح مجاناً. يلزم 710 شموع دقيقة متصلة: 60 للتهيئة و650 فرصة للاختبار.",
            12f, muted, false, 9
        )
        backtestButton = actionButton("تشغيل اختبار 650 فرصة", blue)
        backtestCard.addView(backtestButton, matchWrap())
        backtestButton.setOnClickListener { runHistoricalBacktest() }
        addGap(backtestCard, 8)
        backtestInfo = addText(backtestCard, "لم يُجرَ الاختبار بعد.", 12f, muted, false, 0)

        val note = card("ملاحظات مهمة")
        root.addView(note)
        addText(
            note,
            "الخطة المجانية لا تسمح بالبث المستمر؛ لذلك لا يعرض هذا الإصدار إشارات متصلة كل دقيقة. الاختبار يقيس إغلاق الشمعة التالية تاريخياً، ولا يحاكي سعر التنفيذ أو السبريد أو العائد المتغير. نسبة 80% افتراض حسابي فقط. النتائج السابقة لا تضمن الربح مستقبلاً.",
            12f, muted, false, 0
        )
        addText(
            root,
            "MINUTE RSI  •  FREE DATA MODE  •  READ ONLY",
            10f, muted, false, 0
        ).gravity = Gravity.CENTER
    }

    private fun fetchAndAnalyze() {
        val key = apiKey.text.toString().trim()
        val pair = readSymbol() ?: return
        if (key.isBlank()) {
            showError("أدخل مفتاح OTCFeed المجاني.")
            return
        }

        fetchButton.isEnabled = false
        fetchButton.text = "جارٍ جلب البيانات..."
        status.text = "الحالة: جارٍ الاتصال بمصدر البيانات."
        status.setTextColor(blue)

        worker.execute {
            try {
                val payload = requestCandles(key, pair, 120)
                val bars = closedCandles(payload)
                requireNoGaps(payload)
                require(bars.size >= 60) { "البيانات تحتوي على أقل من 60 شمعة مغلقة." }
                val now = System.currentTimeMillis() / 1000L
                val result = MarketAnalyzer.analyze(bars.takeLast(120), now, marketOpen(payload))
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        renderResult(pair, bars.size, marketOpen(payload), result)
                        status.text = "الحالة: تم جلب لقطة بيانات حديثة بنجاح."
                        quotaInfo.text = dailyQuotaText
                    }
                }
            } catch (e: Exception) {
                val message = e.message ?: "خطأ غير معروف"
                runOnUiThread { if (!isFinishing && !isDestroyed) showError(message) }
            } finally {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        fetchButton.isEnabled = true
                        fetchButton.text = "جلب 120 شمعة مغلقة وتحليلها"
                    }
                }
            }
        }
    }

    private fun runHistoricalBacktest() {
        val key = apiKey.text.toString().trim()
        val pair = readSymbol() ?: return
        if (key.isBlank()) {
            backtestInfo.text = "أدخل مفتاح OTCFeed المجاني أولًا."
            backtestInfo.setTextColor(red)
            return
        }
        backtestButton.isEnabled = false
        backtestButton.text = "جارٍ تحميل التاريخ واختباره..."
        backtestInfo.text = "يتم تنزيل السجل المتاح بطلب API واحد ضمن الحصة اليومية المجانية."
        backtestInfo.setTextColor(blue)

        worker.execute {
            try {
                val bars = fetchHistoryForBacktest(key, pair)
                val report = Backtester.evaluate(bars, true)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) showBacktestReport(pair, report)
                }
            } catch (e: Exception) {
                val message = e.message ?: "تعذر إكمال الاختبار."
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        backtestInfo.text = message
                        backtestInfo.setTextColor(red)
                    }
                }
            } finally {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        backtestButton.isEnabled = true
                        backtestButton.text = "تحميل التاريخ واختبار 650 فرصة"
                    }
                }
            }
        }
    }

    private fun fetchHistoryForBacktest(key: String, pair: String): List<Candle> {
        // One request downloads the free plan's available M1 window (up to 3 days).
        val payload = requestCandles(key, pair, 5000)
        requireNoGaps(payload)
        val bars = closedCandles(payload)
        require(bars.size >= Backtester.MIN_OPPORTUNITIES + 60) {
            "وصلت ${bars.size} شمعة مغلقة فقط. يلزم 710 شموع متصلة لاختبار 650 فرصة. قد يكون الزوج حديثاً أو يحتوي فترات إغلاق/فجوات."
        }
        require(bars.zipWithNext().all { (a, b) -> b.time - a.time == 60L }) {
            "السجل يحتوي فجوات زمنية؛ لم تُحسب أي نسبة نجاح."
        }
        return bars
    }

    private fun requestCandles(key: String, pair: String, limit: Int): JSONObject {
        require(limit in 1..5000) { "عدد الشموع المطلوب غير صالح." }
        val encoded = URLEncoder.encode(pair, "UTF-8")
        val url = URL(
            "https://otcfeed.com/v1/candles?symbol=" + encoded +
                "&broker=quotex&tf=1m&limit=" + limit
        )
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 20000
            setRequestProperty("Authorization", "Bearer " + key)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "MinuteRSI-Android/1.3")
        }
        try {
            val code = connection.responseCode
            connection.getHeaderField("X-RateLimit-Remaining-Day")?.let { remaining ->
                dailyQuotaText = "الطلبات المتبقية اليوم: $remaining من 50"
            }
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code != 200) {
                val detail = try {
                    JSONObject(body).optString("error", body)
                } catch (_: Exception) {
                    body
                }
                val prefix = when (code) {
                    400 -> "رمز الزوج أو معامل الطلب غير صالح. "
                    401 -> "مفتاح OTCFeed غير صحيح أو غير مفعّل. "
                    403 -> "هذا الزوج خارج حد 5 أزواج المجاني اليوم أو أن البيانات المطلوبة خارج نافذة 3 أيام. "
                    429 -> "انتهت حصة الطلبات المجانية اليوم (50 طلباً). تتجدد عند 00:00 UTC. "
                    else -> "رفض مصدر البيانات (HTTP $code). "
                }
                throw IOException(prefix + detail)
            }
            val payload = JSONObject(body)
            if (!payload.optBoolean("ok", false)) {
                throw IOException(payload.optString("error", "أعاد مصدر البيانات استجابة غير صالحة."))
            }
            return payload
        } finally {
            connection.disconnect()
        }
    }

    private fun closedCandles(payload: JSONObject): List<Candle> {
        val array = payload.getJSONArray("candles")
        val now = System.currentTimeMillis() / 1000L
        return (0 until array.length()).mapNotNull { i ->
            val c = array.getJSONObject(i)
            val time = c.optLong("time", 0L)
            if (!c.optBoolean("complete", false) || time <= 0L || time + 60L > now) {
                null
            } else {
                Candle(
                    time,
                    c.getDouble("open"),
                    c.getDouble("high"),
                    c.getDouble("low"),
                    c.getDouble("close")
                )
            }
        }.sortedBy { it.time }
    }

    private fun requireNoGaps(payload: JSONObject) {
        val closed = closedCandles(payload)
        require(closed.size >= 60) { "البيانات تحتوي على أقل من 60 شمعة مكتملة." }
        require(closed.zipWithNext().all { (a, b) -> b.time - a.time == 60L }) {
            "توجد فجوات أو شموع غير مكتملة في سجل الدقيقة؛ لن تُصدر إشارة أو نتيجة اختبار."
        }
    }

    private fun marketOpen(payload: JSONObject): Boolean? {
        val payout = payload.optJSONObject("payout") ?: return null
        return if (payout.has("active") && !payout.isNull("active")) payout.optBoolean("active") else null
    }


    private fun showBacktestReport(pair: String, report: BacktestReport) {
        val rate = report.winRate?.let { String.format(Locale.US, "%.2f%%", it * 100.0) } ?: "غير متاح"
        val net = String.format(Locale.US, "%+.2f وحدة", report.netAt80Payout)
        val drawdown = String.format(Locale.US, "%.2f وحدة", report.maxDrawdown)
        val first = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(report.firstTime * 1000L))
        val last = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(report.lastTime * 1000L))
        backtestInfo.text =
            "الزوج: $pair\n" +
            "فرص الاختبار الأمامية: ${report.opportunities}\n" +
            "إشارات UP/DOWN: ${report.signals}\n" +
            "الانتظار WAIT: ${report.waits}\n" +
            "فوز: ${report.wins}  |  خسارة: ${report.losses}  |  تعادل: ${report.ties}\n" +
            "نسبة الفوز بين الإشارات الحاسمة: $rate\n" +
            "العائد النظري بافتراض 80%: $net\n" +
            "أقصى تراجع: $drawdown\n" +
            "أطول سلسلة خسائر: ${report.maxLosingStreak}\n" +
            "نطاق البيانات: $first — $last\n\n" +
            "ملاحظة: هذا اختبار تاريخي تقريبي، وليس نسبة نجاح مستقبلية أو تدريبًا آليًا. افتراض 80% ثابت ولا يمثل عائد Quotex الفعلي."
        backtestInfo.setTextColor(white)
        quotaInfo.text = dailyQuotaText
    }

    private fun renderResult(pair: String, count: Int, open: Boolean?, result: TechnicalResult) {
        signal.text = when (result.direction) {
            "UP" -> "UP  •  صعود"
            "DOWN" -> "DOWN  •  هبوط"
            else -> "WAIT  •  انتظار"
        }
        signal.setTextColor(when (result.direction) {
            "UP" -> green
            "DOWN" -> red
            else -> amber
        })
        reason.text = result.reason +
            "\nتوافق المؤشرات — صعود: ${result.upVotes}/6، هبوط: ${result.downVotes}/6."
        metrics.text = String.format(
            Locale.US,
            "RSI 14: %.2f\nEMA 9: %.6f\nEMA 21: %.6f\nMACD Histogram: %.7f\nATR 14: %.7f",
            result.rsi, result.ema9, result.ema21, result.macdHistogram, result.atr
        )
        levels.text = String.format(
            Locale.US,
            "الزوج: %s\nالدعم التقريبي (20 شمعة): %.6f\nالمقاومة التقريبية (20 شمعة): %.6f\nآخر إغلاق: %.6f",
            pair, result.support, result.resistance, result.lastClose
        )
        if (open == false) {
            status.text = "حالة السوق: الزوج مغلق بحسب المصدر."
            status.setTextColor(amber)
        } else {
            status.text = "الحالة: البيانات اجتازت فحوص الاتصال والتسلسل الزمني وOHLC."
            status.setTextColor(green)
        }
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            .format(Date((result.lastTime + 60L) * 1000L))
        feedInfo.text = "الشموع المغلقة المستخدمة: $count\nوقت إغلاق آخر شمعة: $time"
        val ageSeconds = maxOf(0L, System.currentTimeMillis() / 1000L - (result.lastTime + 60L))
        liveInfo.text = "عمر آخر شمعة مغلقة: $ageSeconds ثانية — تحديث يدوي"
        quotaInfo.text = dailyQuotaText
    }

    private fun showError(message: String) {
        signal.text = "WAIT  •  لا توجد إشارة"
        signal.setTextColor(amber)
        reason.text = message
        status.text = "الحالة: تعذر اعتماد البيانات."
        status.setTextColor(red)
        feedInfo.text = "لم يتم تحديث التحليل. لا تستخدم آخر نتيجة محفوظة لاتخاذ قرار."
        quotaInfo.text = dailyQuotaText
    }

    private fun showStreamStatus(message: String, color: Int) {
        status.text = "الحالة: $message"
        status.setTextColor(color)
    }

    private fun readSymbol(): String? {
        val pair = symbol.text.toString().trim()
        if (!pair.matches(Regex("[A-Za-z0-9_#./-]{3,40}"))) {
            showStreamStatus("أدخل رمز زوج صالحًا، مثل EURUSD_otc.", red)
            return null
        }
        return pair
    }

    private fun actionButton(label: String, color: Int): Button =
        Button(this).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.rgb(5, 19, 32))
            background = rounded(color, color, 12)
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }

    private fun card(title: String): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(panel, border, 18)
            setPadding(dp(15), dp(13), dp(15), dp(14))
        }
        addText(box, title, 15f, blue, true, 10)
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = dp(12)
        box.layoutParams = params
        return box
    }

    private fun addText(
        parent: LinearLayout,
        value: String,
        size: Float,
        color: Int,
        bold: Boolean,
        bottom: Int
    ): TextView {
        val view = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = Gravity.START
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setLineSpacing(dp(3).toFloat(), 1.0f)
        }
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = dp(bottom)
        parent.addView(view, params)
        return view
    }

    private fun addGap(parent: LinearLayout, height: Int) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(height)))
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun rounded(fill: Int, stroke: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), stroke)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
