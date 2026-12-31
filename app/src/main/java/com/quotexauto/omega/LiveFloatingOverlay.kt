package com.quotexauto.omega

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

class LiveFloatingOverlay(
    private val context: Context,
    private val onClose: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private var signalText: TextView? = null
    private var scoreText: TextView? = null
    private var detailsText: TextView? = null
    private var reasonText: TextView? = null
    private var timerText: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    fun show() {
        if (root != null) return
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(11))
            background = GradientDrawable().apply {
                setColor(Color.rgb(12, 19, 31))
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), Color.rgb(45, 190, 174))
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "Q-ENGINE LIVE"
            textSize = 12f
            setTextColor(Color.rgb(53, 208, 186))
            letterSpacing = 0.06f
        }
        val close = Button(context).apply {
            text = "×"
            textSize = 16f
            minWidth = dp(34)
            minimumWidth = dp(34)
            minHeight = dp(30)
            minimumHeight = dp(30)
            setPadding(0, 0, 0, 0)
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { onClose() }
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(34), 1f))
        header.addView(close, LinearLayout.LayoutParams(dp(34), dp(34)))
        container.addView(header)

        signalText = textView(23f, Color.WHITE, true).also {
            it.setPadding(0, dp(4), 0, dp(1))
            container.addView(it)
        }
        scoreText = textView(11f, Color.LTGRAY, false).also {
            it.setPadding(0, dp(2), 0, dp(5))
            container.addView(it)
        }
        detailsText = textView(11f, Color.rgb(203, 215, 228), false).also {
            container.addView(it)
        }
        timerText = textView(15f, Color.rgb(255, 197, 107), true).also {
            it.setPadding(0, dp(5), 0, dp(3))
            container.addView(it)
        }
        reasonText = textView(10f, Color.LTGRAY, false).also {
            it.maxLines = 2
            container.addView(it)
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val windowParams = WindowManager.LayoutParams(
            dp(266),
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(8)
            y = dp(72)
        }

        var downX = 0f
        var downY = 0f
        var originX = 0
        var originY = 0
        header.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    originX = windowParams.x
                    originY = windowParams.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    windowParams.x = max(0, (originX - (event.rawX - downX)).toInt())
                    windowParams.y = max(0, (originY + event.rawY - downY).toInt())
                    try {
                        windowManager.updateViewLayout(container, windowParams)
                    } catch (_: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }

        root = container
        params = windowParams
        try {
            windowManager.addView(container, windowParams)
        } catch (_: Exception) {
            root = null
            params = null
        }
    }

    fun update(state: LiveUiState) {
        if (root == null) show()
        val signal = state.signal.uppercase()
        val label = when (signal) {
            "CALL" -> "CALL  ↑"
            "PUT" -> "PUT  ↓"
            else -> "WAIT  —"
        }
        signalText?.text = label
        signalText?.setTextColor(
            when (signal) {
                "CALL" -> Color.rgb(61, 211, 135)
                "PUT" -> Color.rgb(255, 95, 91)
                else -> Color.rgb(255, 197, 107)
            }
        )
        scoreText?.text = "SETUP QUALITY " + state.score + "/100   ·   THRESHOLD 62"
        detailsText?.text = state.regime + "  ·  " + state.strategy +
            "\nشموع: " + state.candleCount + "  ·  جودة الصورة: " + (state.quality * 100).toInt() + "%"
        timerText?.text = if (state.locked) {
            "LOCKED  ·  ينتهي خلال 00:" + state.remainingSeconds.coerceIn(0, 59).toString().padStart(2, '0')
        } else if (state.running) {
            "LIVE SCAN  ·  تحليل مستمر"
        } else {
            "ANALYZER STOPPED"
        }
        reasonText?.text = state.reason
    }

    fun remove() {
        val view = root ?: return
        try {
            if (view.parent != null) windowManager.removeView(view)
        } catch (_: Exception) { }
        root = null
        params = null
    }

    private fun textView(size: Float, color: Int, bold: Boolean): TextView =
        TextView(context).apply {
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
