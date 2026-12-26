package com.freeanalyzer.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val pickCode = 41

    private val page = Color.rgb(8, 14, 26)
    private val panel = Color.rgb(17, 28, 46)
    private val field = Color.rgb(10, 20, 35)
    private val border = Color.rgb(39, 59, 85)
    private val white = Color.rgb(238, 244, 252)
    private val muted = Color.rgb(149, 169, 193)
    private val cyan = Color.rgb(75, 186, 255)
    private val green = Color.rgb(44, 211, 157)
    private val red = Color.rgb(255, 104, 119)
    private val amber = Color.rgb(255, 193, 91)

    private lateinit var csvInput: EditText
    private lateinit var status: TextView
    private lateinit var signal: TextView
    private lateinit var reason: TextView
    private lateinit var candleInfo: TextView
    private lateinit var indicators: TextView
    private lateinit var analyzeButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(13, 30, 50), page, Color.rgb(5, 9, 17))
            )
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(24), dp(18), dp(30))
        }
        scroll.addView(root)
        setContentView(scroll)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        addText(heading, "FREE SIGNAL", 25f, white, true, 2)
        addText(heading, "محلل المؤشرات الفنية — M1", 13f, muted, false, 0)
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        val badge = TextView(this).apply {
            text = "OFFLINE • FREE"
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(green)
            gravity = Gravity.CENTER
            background = rounded(Color.rgb(12, 57, 48), Color.rgb(32, 113, 91), 30)
            setPadding(dp(11), dp(8), dp(11), dp(8))
        }
        header.addView(badge)
        root.addView(header)
        addGap(root, 12)
        addText(
            root,
            "حساب تلقائي محلي لـ RSI(14) وEMA(9/21) وMACD(12/26/9). لا يوجد تدريب أو اشتراك أو مفتاح API.",
            13f, white, false, 14
        )

        val source = createCard("1  |  أدخل بيانات الشموع")
        root.addView(source, cardParams())
        addText(
            source,
            "استورد ملف CSV يحتوي على وقت الشمعة وOpen وHigh وLow وClose. لا تضع كلمات مرور أو مفاتيح حساباتك.",
            12f, muted, false, 10
        )
        val importButton = makeButton("اختيار ملف CSV", cyan)
        source.addView(importButton, matchWrap())
        importButton.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/vnd.ms-excel"))
            }
            startActivityForResult(intent, pickCode)
        }
        addGap(source, 10)
        addText(source, "أو الصق محتوى CSV هنا", 12f, muted, true, 5)
        csvInput = EditText(this).apply {
            hint = "time,open,high,low,close\n1735200000,1.1000,1.1010,1.0990,1.1005"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 12f
            gravity = Gravity.TOP or Gravity.START
            minLines = 6
            maxLines = 12
            setSingleLine(false)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = rounded(field, border, 14)
            setPadding(dp(13), dp(12), dp(13), dp(12))
        }
        source.addView(csvInput, matchWrap())
        addGap(source, 10)
        analyzeButton = makeButton("احسب المؤشرات وأصدر القرار", green)
        source.addView(analyzeButton, matchWrap())
        analyzeButton.setOnClickListener { analyzeCsv() }

        val signalCard = createCard("2  |  نتيجة التحليل")
        root.addView(signalCard, cardParams())
        signal = addText(signalCard, "WAIT  •  بانتظار بيانات الشموع", 24f, amber, true, 7)
        reason = addText(signalCard, "لن يصدر اتجاه قبل التحقق من 60 شمعة صحيحة ومغلقة ومتتابعة.", 13f, muted, false, 0)

        val indicatorCard = createCard("3  |  المؤشرات المحسوبة")
        root.addView(indicatorCard, cardParams())
        indicators = addText(
            indicatorCard,
            "RSI (14)                 —\nEMA (9)                  —\nEMA (21)                 —\nMACD Line               —\nMACD Signal             —\nMACD Histogram          —",
            14f, white, false, 0
        )

        val qualityCard = createCard("4  |  جودة البيانات")
        root.addView(qualityCard, cardParams())
        candleInfo = addText(qualityCard, "الشموع المستوردة: —\nآخر إغلاق: —\nتوافق الأصوات: —", 12f, muted, false, 0)
        status = addText(root, "الحالة: يعمل محلياً — لا يحتاج اتصالاً بالإنترنت.", 11f, green, false, 10)

        val note = createCard("حدود الاستخدام")
        root.addView(note, cardParams())
        addText(
            note,
            "هذا الإصدار لا يتصل بخوادم Quotex ولا يجلب أسعار OTC تلقائياً؛ لا يمكن افتراض أن أي مصدر عام مجاني يطابق أسعار OTC الخاصة بالوسيط. استخدم CSV من مصدر يطابق الأصل نفسه وإطار الدقيقة. إن اختلف المصدر، فلن تمثل النتيجة سعر Quotex. UP وDOWN قرارات فنية وليست ضماناً لاتجاه الشمعة التالية أو الربح.",
            12f, amber, false, 0
        )
        addText(root, "FREE SIGNAL ANALYZER  •  LOCAL CALCULATION ONLY", 9f, muted, false, 0).gravity = Gravity.CENTER
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickCode || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        status.text = "الحالة: جارٍ قراءة ملف CSV..."
        status.setTextColor(cyan)
        worker.execute {
            try {
                val content = contentResolver.openInputStream(uri)?.use { input ->
                    BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
                } ?: throw IllegalArgumentException("تعذر فتح الملف.")
                runOnUiThread {
                    csvInput.setText(content)
                    status.text = "تم استيراد الملف محلياً. اضغط زر التحليل."
                    status.setTextColor(green)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = e.message ?: "فشل قراءة الملف."
                    status.setTextColor(red)
                }
            }
        }
    }

    private fun analyzeCsv() {
        val raw = csvInput.text.toString()
        if (raw.isBlank()) {
            showError("استورد ملف CSV أو الصق بيانات الشموع أولاً.")
            return
        }
        analyzeButton.isEnabled = false
        analyzeButton.text = "جارٍ حساب المؤشرات..."
        status.text = "الحالة: يجري الحساب محلياً على الهاتف."
        status.setTextColor(cyan)

        worker.execute {
            try {
                val bars = CsvParser.parse(raw)
                val result = MarketAnalyzer.analyze(bars)
                runOnUiThread {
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
                    reason.text = result.reason
                    indicators.text = listOf(
                        "RSI (14)                 " + fmt(result.rsi),
                        "EMA (9)                  " + fmt(result.ema9),
                        "EMA (21)                 " + fmt(result.ema21),
                        "MACD Line               " + fmt(result.macdLine),
                        "MACD Signal             " + fmt(result.macdSignal),
                        "MACD Histogram          " + fmt(result.macdHistogram)
                    ).joinToString("\n")
                    val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US)
                    formatter.timeZone = TimeZone.getTimeZone("UTC")
                    val date = formatter.format(Date(result.lastTime * 1000L))
                    candleInfo.text =
                        "الشموع المستخدمة: " + result.candleCount +
                            "\nآخر شمعة مغلقة: " + date +
                            "\nالأصوات الصاعدة: " + result.upVotes + "  |  الهابطة: " + result.downVotes
                    status.text = "اكتمل التحليل محلياً. لم يتم إرسال أي بيانات إلى الإنترنت."
                    status.setTextColor(green)
                }
            } catch (e: Exception) {
                runOnUiThread { showError(e.message ?: "تعذر تحليل الملف.") }
            } finally {
                runOnUiThread {
                    analyzeButton.isEnabled = true
                    analyzeButton.text = "احسب المؤشرات وأصدر القرار"
                }
            }
        }
    }

    private fun showError(message: String) {
        signal.text = "WAIT  •  لا توجد إشارة"
        signal.setTextColor(amber)
        reason.text = message
        status.text = "الحالة: يلزم تصحيح البيانات قبل التحليل."
        status.setTextColor(red)
    }

    private fun createCard(title: String): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(panel, border, 18)
            setPadding(dp(15), dp(14), dp(15), dp(15))
        }
        addText(box, title, 14f, cyan, true, 10)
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
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.START
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(0, 0, 0, dp(bottom))
            parent.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun makeButton(label: String, color: Int): Button = Button(this).apply {
        text = label
        textSize = 14f
        isAllCaps = false
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.rgb(5, 18, 30))
        background = rounded(color, color, 14)
        minHeight = dp(50)
        setPadding(dp(10), dp(7), dp(10), dp(7))
    }

    private fun rounded(fill: Int, outline: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), outline)
        }

    private fun cardParams() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)
    private fun addGap(parent: LinearLayout, height: Int) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(height)))
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun fmt(value: Double): String = String.format(Locale.US, "%.6f", value)

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
