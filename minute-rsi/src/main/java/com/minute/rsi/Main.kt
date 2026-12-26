package com.minute.rsi

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import java.util.TreeMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class Main : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val streamWorker = Executors.newSingleThreadExecutor()
    private val streamRunning = AtomicBoolean(false)
    @Volatile private var streamClient: OtcStreamClient? = null

    private lateinit var apiKey: EditText
    private lateinit var symbol: EditText
    private lateinit var fetchButton: Button
    private lateinit var startStreamButton: Button
    private lateinit var stopStreamButton: Button
    private lateinit var backtestButton: Button
    private lateinit var status: TextView
    private lateinit var signal: TextView
    private lateinit var reason: TextView
    private lateinit var metrics: TextView
    private lateinit var levels: TextView
    private lateinit var feedInfo: TextView
    private lateinit var liveInfo: TextView
    private lateinit var backtestInfo: TextView

    private val page = Color.rgb(8, 14, 27)
    private val panel = Color.rgb(16, 26, 45)
    private val border = Color.rgb(36, 53, 78)
    private val white = Color.rgb(236, 243, 252)
    private val muted = Color.rgb(147, 164, 187)
    private val blue = Color.rgb(52, 177, 238)
    private val green = Color.rgb(40, 190, 130)
    private val red = Color.rgb(238, 92, 105)
    private val amber = Color.rgb(236, 176, 73)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(page)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(22), dp(18), dp(28))
        }
        scroll.addView(root)
        setContentView(scroll)

        val heading = TextView(this).apply {
            text = "QUOTEX  •  M1 ANALYZER  1.2"
            textSize = 21f
            setTextColor(white)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        root.addView(heading)
        addText(root, "محلل شموع الدقيقة — بث حي واختبار تاريخي", 14f, muted, false, 5)
        addText(root, "قراءة أسعار فقط؛ لا يتصل بحساب Quotex ولا ينفذ صفقات.", 12f, amber, false, 14)

        val connection = card("مصدر البيانات")
        root.addView(connection)
        addText(connection, "OTCharts مصدر مستقل غير رسمي. لا تدخل كلمة مرور Quotex أو بيانات جلسة الوسيط.", 13f, muted, false, 8)

        apiKey = EditText(this).apply {
            hint = "مفتاح OTCharts (Bearer API key)"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
            isSaveEnabled = false
            background = rounded(Color.rgb(10, 18, 32), border, 12)
            setPadding(dp(13), dp(12), dp(13), dp(12))
        }
        connection.addView(apiKey, matchWrap())
        addGap(connection, 9)

        symbol = EditText(this).apply {
            setText("EURUSD_otc")
            hint = "رمز الزوج كما يظهر في فهرس Quotex"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 15f
            isSingleLine = true
            background = rounded(Color.rgb(10, 18, 32), border, 12)
            setPadding(dp(13), dp(12), dp(13), dp(12))
        }
        connection.addView(symbol, matchWrap())
        addGap(connection, 10)

        fetchButton = actionButton("جلب 120 شمعة مغلقة وتحليلها", blue)
        connection.addView(fetchButton, matchWrap())
        fetchButton.setOnClickListener { fetchAndAnalyze() }
        addGap(connection, 8)

        startStreamButton = actionButton("بدء البث اللحظي", green)
        connection.addView(startStreamButton, matchWrap())
        startStreamButton.setOnClickListener { startLiveStream() }
        addGap(connection, 6)

        stopStreamButton = actionButton("إيقاف البث", red)
        stopStreamButton.isEnabled = false
        connection.addView(stopStreamButton, matchWrap())
        stopStreamButton.setOnClickListener { stopLiveStream() }

        addText(
            connection,
            "البث عبر SSE ويتطلب خطة OTCharts مدفوعة. المفتاح المجاني لا يتيح البث. أبقِ التطبيق مفتوحًا أثناء البث؛ إغلاقه يوقف الاتصال.",
            11f, muted, false, 0
        )

        val signalCard = card("قرار التحليل")
        root.addView(signalCard)
        signal = addText(signalCard, "WAIT  |  انتظار البيانات", 26f, amber, true, 4)
        reason = addText(signalCard, "يتم إصدار الاتجاه بعد إغلاق الشمعة فقط، وليس أثناء تكوّنها.", 13f, muted, false, 10)

        val metricsCard = card("المؤشرات الفنية")
        root.addView(metricsCard)
        metrics = addText(metricsCard, "RSI 14: —\nEMA 9: —\nEMA 21: —\nMACD Histogram: —\nATR 14: —", 14f, white, false, 0)

        val levelsCard = card("مستويات السوق")
        root.addView(levelsCard)
        levels = addText(levelsCard, "الدعم: —\nالمقاومة: —\nآخر إغلاق: —", 14f, white, false, 0)

        val feedCard = card("حالة البث وسلامة البيانات")
        root.addView(feedCard)
        status = addText(feedCard, "الحالة: لم يتم الاتصال بعد.", 13f, muted, false, 4)
        liveInfo = addText(feedCard, "السعر اللحظي: —\nالشمعة الحالية: —", 12f, muted, false, 4)
        feedInfo = addText(feedCard, "الشموع المغلقة: —\nآخر إغلاق شمعة: —", 12f, muted, false, 0)

        val backtestCard = card("الاختبار التاريخي — 650 فرصة")
        root.addView(backtestCard)
        backtestButton = actionButton("تحميل التاريخ واختبار 650 فرصة", blue)
        backtestCard.addView(backtestButton, matchWrap())
        backtestButton.setOnClickListener { runHistoricalBacktest() }
        addGap(backtestCard, 8)
        backtestInfo = addText(
            backtestCard,
            "لم يُجرَ الاختبار بعد. يتطلب 710 شموع دقيقة متصلة: 60 شمعة تهيئة + 650 فرصة مستقبلية.",
            12f, muted, false, 0
        )

        val note = card("حدود ودقة الاختبار")
        root.addView(note)
        addText(
            note,
            "الاختبار يحاكي اتجاه إغلاق الشمعة التالية بعد إغلاق الحالية؛ لا يحاكي سعر تنفيذ الصفقة أو السبريد أو تغيّر العائد الفعلي. عائد 80% المستخدم افتراض حسابي فقط. الاختبار ليس تدريبًا آليًا ولا يضمن نتائج مستقبلية. بيانات Quotex المجانية لا تتجاوز آخر 360 شمعة ولا تتيح التاريخ الأقدم؛ يلزم اشتراك يدعم الأرشيف لإتمام 650 فرصة.",
            12f, muted, false, 0
        )
    }

    private fun fetchAndAnalyze() {
        val key = apiKey.text.toString().trim()
        val pair = readSymbol() ?: return
        if (key.isBlank()) {
            showError("أدخل مفتاح OTCharts.")
            return
        }

        fetchButton.isEnabled = false
        fetchButton.text = "جارٍ جلب البيانات..."
        status.text = "الحالة: جارٍ الاتصال بمصدر البيانات."
        status.setTextColor(blue)

        worker.execute {
            try {
                val payload = requestCandles(key, pair, 120, null)
                val bars = closedCandles(payload)
                requireNoGaps(payload)
                require(bars.size >= 60) { "البيانات تحتوي على أقل من 60 شمعة مغلقة." }
                val now = System.currentTimeMillis() / 1000L
                val result = MarketAnalyzer.analyze(bars.takeLast(120), now, marketOpen(payload))
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        renderResult(pair, bars.size, marketOpen(payload), result)
                        status.text = "الحالة: تم جلب لقطة بيانات حديثة بنجاح."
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

    private fun startLiveStream() {
        val key = apiKey.text.toString().trim()
        val pair = readSymbol() ?: return
        if (key.isBlank()) {
            showStreamStatus("أدخل مفتاح OTCharts قبل بدء البث.", red)
            return
        }
        if (!streamRunning.compareAndSet(false, true)) return

        startStreamButton.isEnabled = false
        stopStreamButton.isEnabled = true
        status.text = "الحالة: يجري تحميل شموع التهيئة ثم فتح البث."
        status.setTextColor(blue)
        signal.text = "WAIT  •  تهيئة البث"
        signal.setTextColor(amber)
        reason.text = "لا توجد إشارة حتى وصول بيانات البث والتحقق من اتصال الشموع."

        streamWorker.execute {
            try {
                val seedPayload = requestCandles(key, pair, 120, null)
                requireNoGaps(seedPayload)
                val history = closedCandles(seedPayload).toMutableList()
                require(history.size >= 60) { "لا توجد 60 شمعة مغلقة كافية لتهيئة البث." }
                require(history.zipWithNext().all { (a, b) -> b.time - a.time == 60L }) {
                    "شموع التهيئة متقطعة. أصلح مصدر البيانات ثم أعد المحاولة."
                }

                var currentStart: Long? = null
                var currentOpen = 0.0
                var currentHigh = 0.0
                var currentLow = 0.0
                var currentClose = 0.0
                var gapDetected = false
                var marketClosed = false

                val client = OtcStreamClient(
                    apiKey = key,
                    symbol = pair,
                    onEvent = { event, json ->
                        when (event) {
                            "connected" -> {
                                val subscribed = json?.optJSONArray("symbols")
                                val accepted = subscribed != null &&
                                    (0 until subscribed.length()).any { subscribed.optString(it) == pair }
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        if (accepted) showStreamStatus("البث متصل — $pair", green)
                                        else showStreamStatus("تم فتح البث لكن الزوج غير موجود ضمن الاشتراك.", red)
                                    }
                                }
                            }
                            "closed" -> {
                                marketClosed = true
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        signal.text = "WAIT  •  الزوج مغلق"
                                        signal.setTextColor(amber)
                                        reason.text = "أبلغ مصدر البيانات أن هذا الزوج مغلق للتداول."
                                        showStreamStatus("الزوج مغلق بحسب OTCharts.", amber)
                                    }
                                }
                            }
                            "dropped" -> {
                                gapDetected = true
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        signal.text = "WAIT  •  انقطاع بيانات"
                                        signal.setTextColor(amber)
                                        reason.text = "انقطع تدفق الزوج. أوقف البث وأعد تشغيله لتحديث شموع التهيئة."
                                        showStreamStatus("المصدر أبلغ عن إسقاط/إعادة تشغيل تغذية الزوج.", amber)
                                    }
                                }
                            }
                            "unavailable" -> runOnUiThread {
                                if (!isFinishing && !isDestroyed) showStreamStatus("خدمة المؤشر غير متاحة مؤقتًا؛ البث قد يستأنف.", amber)
                            }
                            "replaced" -> {
                                gapDetected = true
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) showStreamStatus("استُبدل اتصال البث باتصال أحدث على الحساب نفسه.", red)
                                }
                            }
                            "invalid_tick" -> runOnUiThread {
                                if (!isFinishing && !isDestroyed) showStreamStatus("وصلت قراءة سعر غير صالحة؛ تم تجاهلها.", amber)
                            }
                        }
                    },
                    onTick = tickHandler@{ tick ->
                        if (tick.symbol != pair || marketClosed) return@tickHandler
                        val bucket = (tick.time / 60L) * 60L
                        val start = currentStart

                        if (start == null) {
                            val expected = history.last().time + 60L
                            if (bucket != expected) gapDetected = true
                            currentStart = bucket
                            currentOpen = tick.price
                            currentHigh = tick.price
                            currentLow = tick.price
                            currentClose = tick.price
                        } else if (bucket == start) {
                            currentHigh = maxOf(currentHigh, tick.price)
                            currentLow = minOf(currentLow, tick.price)
                            currentClose = tick.price
                        } else if (bucket > start) {
                            val completed = Candle(start, currentOpen, currentHigh, currentLow, currentClose)
                            val expectedStart = history.last().time + 60L
                            if (start == expectedStart && bucket - start == 60L && !gapDetected) {
                                history.add(completed)
                                while (history.size > 180) history.removeAt(0)
                                try {
                                    val decision = MarketAnalyzer.analyze(history.takeLast(120), tick.time, !marketClosed)
                                    runOnUiThread {
                                        if (!isFinishing && !isDestroyed) {
                                            renderResult(pair, history.size, true, decision)
                                            status.text = "الحالة: بث مباشر؛ أُغلقت شمعة جديدة واجتازت فحوص البيانات."
                                            status.setTextColor(green)
                                        }
                                    }
                                } catch (e: Exception) {
                                    runOnUiThread {
                                        if (!isFinishing && !isDestroyed) {
                                            signal.text = "WAIT  •  انتظار شموع سليمة"
                                            signal.setTextColor(amber)
                                            reason.text = e.message ?: "تعذر تحليل الشمعة المغلقة."
                                        }
                                    }
                                }
                            } else {
                                gapDetected = true
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        signal.text = "WAIT  •  فجوة زمنية"
                                        signal.setTextColor(amber)
                                        reason.text = "اكتُشفت دقيقة مفقودة أو توقيت غير متصل. لن تصدر إشارة حتى إعادة تهيئة البث."
                                    }
                                }
                            }
                            currentStart = bucket
                            currentOpen = tick.price
                            currentHigh = tick.price
                            currentLow = tick.price
                            currentClose = tick.price
                        } else {
                            return@tickHandler
                        }

                        val candleText = String.format(
                            Locale.US,
                            "O %.6f  H %.6f  L %.6f  C %.6f",
                            currentOpen, currentHigh, currentLow, currentClose
                        )
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                liveInfo.text = String.format(
                                    Locale.US,
                                    "السعر اللحظي: %.6f  |  %s\nالشمعة الحالية: %s",
                                    tick.price, pair, candleText
                                )
                                if (gapDetected) showStreamStatus("البث قائم لكن هناك فجوة؛ الإشارات متوقفة حتى إعادة التهيئة.", amber)
                            }
                        }
                    },
                    onFailure = { message ->
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                showStreamStatus(message, red)
                                signal.text = "WAIT  •  البث متوقف"
                                signal.setTextColor(amber)
                                reason.text = "لم يصدر تحليل جديد بعد توقف الاتصال."
                            }
                        }
                    }
                )
                streamClient = client
                client.listen()
            } catch (e: Exception) {
                val message = e.message ?: "تعذر بدء البث."
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        showStreamStatus(message, red)
                        signal.text = "WAIT  •  لا يوجد بث"
                        signal.setTextColor(amber)
                        reason.text = message
                    }
                }
            } finally {
                streamClient = null
                streamRunning.set(false)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        startStreamButton.isEnabled = true
                        stopStreamButton.isEnabled = false
                    }
                }
            }
        }
    }

    private fun stopLiveStream() {
        streamClient?.stop()
        streamRunning.set(false)
        stopStreamButton.isEnabled = false
        startStreamButton.isEnabled = true
        showStreamStatus("تم طلب إيقاف البث.", muted)
    }

    private fun runHistoricalBacktest() {
        val key = apiKey.text.toString().trim()
        val pair = readSymbol() ?: return
        if (key.isBlank()) {
            backtestInfo.text = "أدخل مفتاح OTCharts أولًا."
            backtestInfo.setTextColor(red)
            return
        }
        backtestButton.isEnabled = false
        backtestButton.text = "جارٍ تحميل التاريخ واختباره..."
        backtestInfo.text = "يتم طلب سجل تاريخي مرة واحدة لكل صفحة؛ لا توجد طلبات دورية."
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
        val all = TreeMap<Long, Candle>()
        var before: Long? = null
        var pages = 0
        while (all.size < Backtester.MIN_OPPORTUNITIES + 60 && pages < 4) {
            val payload = try {
                requestCandles(key, pair, 500, before)
            } catch (e: IOException) {
                if (before != null && e.message.orEmpty().contains("403")) {
                    throw IOException(
                        "مفتاحك لا يتيح الأرشيف التاريخي. الخطة المجانية توفر آخر 360 شمعة فقط ولا تدعم before=. يتطلب اختبار 650 فرصة 710 شموع متصلة وخطة تسمح بالتاريخ الأقدم."
                    )
                }
                throw e
            }
            requireNoGaps(payload)
            val page = closedCandles(payload)
            if (page.isEmpty()) break
            page.zipWithNext().forEach { (a, b) ->
                require(b.time - a.time == 60L) { "تحتوي إحدى صفحات التاريخ على فجوة زمنية؛ أوقف الاختبار." }
            }
            page.forEach { all[it.time] = it }
            pages++
            val oldest = page.minOf { it.time }
            if (before != null && oldest >= before!!) break
            before = oldest
            if (payload.optBoolean("exhausted", false)) break
        }

        val bars = all.values.toList()
        require(bars.size >= Backtester.MIN_OPPORTUNITIES + 60) {
            "وصلت ${bars.size} شمعة فقط. يلزم 710 شموع متصلة لاختبار 650 فرصة مستقلة. قد تكون الخطة أو أرشيف هذا الزوج محدودًا."
        }
        require(bars.zipWithNext().all { (a, b) -> b.time - a.time == 60L }) {
            "التاريخ المسترجع يحتوي فجوات بين الصفحات؛ لم يُحسب أي معدل نجاح."
        }
        return bars
    }

    private fun requestCandles(key: String, pair: String, limit: Int, before: Long?): JSONObject {
        val encoded = URLEncoder.encode(pair, "UTF-8")
        val query = StringBuilder(
            "https://otcharts.com/v1/candles?venue=quotex&symbol=" + encoded + "&tf=60&limit=" + limit
        )
        if (before != null) query.append("&before=").append(before)
        val connection = (URL(query.toString()).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 20000
            setRequestProperty("Authorization", "Bearer " + key)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "MinuteRSI-Android/1.2")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code != 200) {
                val detail = try { JSONObject(body).optString("error", body) } catch (_: Exception) { body }
                val prefix = when (code) {
                    401 -> "مفتاح API غير صحيح أو غير مفعّل. "
                    402 -> "الخطة غير متاحة لهذا الحساب حاليًا. "
                    403 -> "الخطة لا تتيح هذا السوق أو الوصول المطلوب. "
                    404 -> "رمز الزوج غير موجود في فهرس Quotex. "
                    429 -> "تم استنفاد حد الطلبات؛ أوقف المحاولات المتكررة. "
                    else -> "رفض مصدر البيانات (HTTP " + code + "). "
                }
                throw IOException(prefix + detail)
            }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun closedCandles(payload: JSONObject): List<Candle> {
        val array = payload.getJSONArray("candles")
        val now = System.currentTimeMillis() / 1000L
        return (0 until array.length()).map { i ->
            val c = array.getJSONObject(i)
            Candle(c.getLong("time"), c.getDouble("open"), c.getDouble("high"), c.getDouble("low"), c.getDouble("close"))
        }.filter { it.time + 60L <= now }.sortedBy { it.time }
    }

    private fun requireNoGaps(payload: JSONObject) {
        val gaps = payload.optJSONObject("gaps")
            ?: throw IOException("لم يرسل المصدر بيان فجوات الشموع؛ لا يمكن اعتماد البيانات.")
        if (gaps.optInt("missingBars", -1) != 0 || gaps.optInt("runs", -1) != 0) {
            throw IOException("المصدر أبلغ عن فجوات في سجل الشموع. لن أصدر إشارة أو نتيجة اختبار.")
        }
    }

    private fun marketOpen(payload: JSONObject): Boolean? =
        if (payload.has("open") && !payload.isNull("open")) payload.getBoolean("open") else null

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
    }

    private fun showError(message: String) {
        signal.text = "WAIT  •  لا توجد إشارة"
        signal.setTextColor(amber)
        reason.text = message
        status.text = "الحالة: تعذر اعتماد البيانات."
        status.setTextColor(red)
        feedInfo.text = "لم يتم تحديث التحليل. لا تستخدم آخر نتيجة محفوظة لاتخاذ قرار."
    }

    private fun showStreamStatus(message: String, color: Int) {
        status.text = "البث: $message"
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
        streamClient?.stop()
        streamRunning.set(false)
        streamWorker.shutdownNow()
        worker.shutdownNow()
        super.onDestroy()
    }
}
