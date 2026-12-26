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
import java.util.concurrent.Executors

class Main : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var apiKey: EditText
    private lateinit var symbol: EditText
    private lateinit var fetchButton: Button
    private lateinit var status: TextView
    private lateinit var signal: TextView
    private lateinit var reason: TextView
    private lateinit var metrics: TextView
    private lateinit var levels: TextView
    private lateinit var feedInfo: TextView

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
            text = "QUOTEX  •  M1 ANALYZER"
            textSize = 21f
            setTextColor(white)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        root.addView(heading)
        addText(root, "محلل شموع الدقيقة — قراءة فنية مستقلة", 14f, muted, false, 5)
        addText(root, "لا يتصل بحساب Quotex ولا ينفذ صفقات.", 12f, amber, false, 14)

        val connection = card("مصدر البيانات")
        root.addView(connection)
        addText(connection, "مصدر خارجي: OTCharts — ليس واجهة رسمية من Quotex. لا تدخل كلمة مرور Quotex أو بيانات حسابك.", 13f, muted, false, 8)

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
            hint = "رمز الزوج مثل EURUSD_otc"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 15f
            isSingleLine = true
            background = rounded(Color.rgb(10, 18, 32), border, 12)
            setPadding(dp(13), dp(12), dp(13), dp(12))
        }
        connection.addView(symbol, matchWrap())
        addGap(connection, 10)

        fetchButton = Button(this).apply {
            text = "جلب 120 شمعة مغلقة وتحليلها"
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.rgb(5, 19, 32))
            background = rounded(blue, blue, 12)
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }
        connection.addView(fetchButton, matchWrap())
        addText(connection, "الجلب يدوي فقط لتجنب استنزاف حصة API. البث الحي يتطلب خطة تدعم streaming.", 11f, muted, false, 0)
        fetchButton.setOnClickListener { fetchAndAnalyze() }

        val signalCard = card("قرار التحليل")
        root.addView(signalCard)
        signal = addText(signalCard, "WAIT  |  انتظار البيانات", 26f, amber, true, 4)
        reason = addText(signalCard, "لن تظهر إشارة قبل استلام شموع متصلة ومغلقة وحديثة.", 13f, muted, false, 10)

        val metricsCard = card("المؤشرات الفنية")
        root.addView(metricsCard)
        metrics = addText(metricsCard, "RSI 14: —\nEMA 9: —\nEMA 21: —\nMACD Histogram: —\nATR 14: —", 14f, white, false, 0)

        val levelsCard = card("مستويات السوق")
        root.addView(levelsCard)
        levels = addText(levelsCard, "الدعم: —\nالمقاومة: —\nآخر إغلاق: —", 14f, white, false, 0)

        val feedCard = card("سلامة البيانات")
        root.addView(feedCard)
        status = addText(feedCard, "الحالة: لم يتم الاتصال بعد.", 13f, muted, false, 4)
        feedInfo = addText(feedCard, "الشموع: —\nآخر تحديث: —", 12f, muted, false, 0)

        val note = card("حدود النظام")
        root.addView(note)
        addText(note, "هذه نسخة تحليل فني قائمة على قواعد RSI وEMA وMACD وATR، وليست نموذج تعلم آلي مدرّبًا. عدد توافق المؤشرات ليس نسبة نجاح. بيانات OTC قد تختلف عن السعر الظاهر لديك؛ طابق الزوج والوقت مع منصة Quotex قبل أي قرار.", 12f, muted, false, 0)
    }

    private fun fetchAndAnalyze() {
        val key = apiKey.text.toString().trim()
        val pair = symbol.text.toString().trim()
        if (key.isBlank() || !pair.matches(Regex("[A-Za-z0-9_#./-]{3,40}"))) {
            showError("أدخل مفتاح OTCharts ورمز زوج صالح.")
            return
        }

        fetchButton.isEnabled = false
        fetchButton.text = "جارٍ جلب البيانات..."
        status.text = "الحالة: جارٍ الاتصال بمصدر البيانات."
        status.setTextColor(blue)

        worker.execute {
            try {
                val payload = requestCandles(key, pair)
                val candlesJson = payload.getJSONArray("candles")
                val now = System.currentTimeMillis() / 1000L
                val bars = (0 until candlesJson.length()).map { i ->
                    val c = candlesJson.getJSONObject(i)
                    Candle(c.getLong("time"), c.getDouble("open"), c.getDouble("high"), c.getDouble("low"), c.getDouble("close"))
                }.filter { it.time + 60L <= now }.sortedBy { it.time }.takeLast(120)

                val gaps = payload.optJSONObject("gaps")
                if (gaps == null || gaps.optInt("missingBars", -1) != 0 || gaps.optInt("runs", -1) != 0) {
                    throw IOException("المصدر أبلغ عن فجوات في سجل الشموع. لن أصدر إشارة.")
                }
                val openState = if (payload.has("open") && !payload.isNull("open")) payload.getBoolean("open") else null
                val result = MarketAnalyzer.analyze(bars, now, openState)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) renderResult(pair, bars.size, openState, result)
                }
            } catch (e: Exception) {
                val message = e.message ?: "خطأ غير معروف"
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) showError(message)
                }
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

    private fun requestCandles(key: String, pair: String): JSONObject {
        val encoded = URLEncoder.encode(pair, "UTF-8")
        val url = URL("https://otcharts.com/v1/candles?venue=quotex&symbol=" + encoded + "&tf=60&limit=120")
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 12000
        connection.readTimeout = 15000
        connection.setRequestProperty("Authorization", "Bearer " + key)
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "MinuteRSI-Android/1.1")
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code != 200) {
                val detail = try {
                    JSONObject(body).optString("error", body)
                } catch (_: Exception) {
                    body
                }
                val prefix = when (code) {
                    401 -> "مفتاح API غير صحيح أو غير مفعّل. "
                    402 -> "الخطة غير متاحة لهذا الحساب حاليًا. "
                    403 -> "الخطة لا تتيح سوق Quotex أو هذا الزوج. "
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

    private fun renderResult(pair: String, count: Int, marketOpen: Boolean?, result: TechnicalResult) {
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
        reason.text = result.reason + "\nتوافق المؤشرات — صعود: " + result.upVotes + "/5، هبوط: " + result.downVotes + "/5."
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
        status.text = "الحالة: البيانات اجتازت فحوص الاتصال والتسلسل الزمني وOHLC."
        status.setTextColor(green)
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            .format(Date((result.lastTime + 60L) * 1000L))
        feedInfo.text = "الشموع المغلقة المستخدمة: " + count +
            "\nحالة الزوج لدى المصدر: " + (marketOpen?.toString() ?: "غير معروفة") +
            "\nوقت إغلاق آخر شمعة: " + time
    }

    private fun showError(message: String) {
        signal.text = "WAIT  •  لا توجد إشارة"
        signal.setTextColor(amber)
        reason.text = message
        status.text = "الحالة: تعذر اعتماد البيانات."
        status.setTextColor(red)
        feedInfo.text = "لم يتم تحديث التحليل. لا تستخدم آخر نتيجة محفوظة لاتخاذ قرار."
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

    private fun addText(parent: LinearLayout, value: String, size: Float, color: Int, bold: Boolean, bottom: Int): TextView {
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
