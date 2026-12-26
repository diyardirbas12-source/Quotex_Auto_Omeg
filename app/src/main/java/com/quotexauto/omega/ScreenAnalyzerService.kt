package com.quotexauto.omega

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import android.content.pm.ServiceInfo

class ScreenAnalyzerService : Service() {
    companion object {
        const val ACTION_START = "com.quotexauto.omega.START_SCREEN_ANALYSIS"
        const val ACTION_STOP = "com.quotexauto.omega.STOP_SCREEN_ANALYSIS"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_DATA = "projection_result_data"
        private const val NOTIFICATION_ID = 9421
        private const val CHANNEL_ID = "quotex_vision_capture"
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastFrameAt = 0L
    private var shuttingDown = false

    private var windowManager: WindowManager? = null
    private var overlay: LinearLayout? = null
    private var signalText: TextView? = null
    private var detailsText: TextView? = null
    private var reasonText: TextView? = null
    private var overlayParams: WindowManager.LayoutParams? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            mainHandler.post {
                VisionStateStore.reset(this@ScreenAnalyzerService, "أوقف النظام مشاركة الشاشة")
                stopSession(removeNotification = true)
            }
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            // The user may rotate the phone or switch the captured app window.
            mainHandler.post { recreateVirtualDisplay(width, height) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                VisionStateStore.reset(this, "تم إيقاف التحليل")
                stopSession(removeNotification = true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val data = readProjectionIntent(intent)
                if (data == null) {
                    VisionStateStore.reset(this, "لم يصل إذن التقاط الشاشة")
                    stopSelf()
                    return START_NOT_STICKY
                }
                try {
                    startCaptureForeground()
                    beginCapture(resultCode, data)
                } catch (error: Exception) {
                    VisionStateStore.reset(this, "تعذر بدء الالتقاط: " + (error.message ?: "خطأ غير معروف"))
                    stopSession(removeNotification = true)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun readProjectionIntent(intent: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_DATA)
        }
    }

    private fun startCaptureForeground() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Quotex screen analysis",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Visible notification while the user-approved screen analysis is active"
                    setShowBadge(false)
                }
            )
        }

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("Q-Lens: تحليل شاشة Quotex يعمل")
            .setContentText("التقاط محلي للشاشة وحساب RSI وEMA وMACD. لا ينفذ صفقات.")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun beginCapture(resultCode: Int, data: Intent) {
        if (!Settings.canDrawOverlays(this)) {
            throw IllegalStateException("امنح إذن النافذة العائمة أولاً")
        }

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val newProjection = manager.getMediaProjection(resultCode, data)
            ?: throw IllegalStateException("رفض النظام إذن التقاط الشاشة")

        projection = newProjection
        newProjection.registerCallback(projectionCallback, mainHandler)

        workerThread = HandlerThread("QuotexVisionFrames").also { it.start() }
        workerHandler = Handler(workerThread!!.looper)

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastFrameAt < 850L) return@setOnImageAvailableListener
                lastFrameAt = now

                val bitmap = imageToBitmap(image) ?: return@setOnImageAvailableListener
                try {
                    val analysis = ChartVisionAnalyzer.analyze(bitmap)
                    val status = when {
                        analysis.detectedCandles == 0 -> "لم أكتشف شموعاً ملونة داخل منطقة الرسم"
                        analysis.detectedCandles < 41 -> "تم اكتشاف " + analysis.detectedCandles + " شمعة؛ أظهر 41 شمعة أو أكثر"
                        else -> "تحليل بصري مباشر؛ آخر تحديث " +
                            java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                    }
                    VisionStateStore.write(
                        this@ScreenAnalyzerService,
                        true,
                        status,
                        analysis.detectedCandles,
                        analysis.decision
                    )
                    mainHandler.post { updateOverlay(analysis) }
                } finally {
                    bitmap.recycle()
                }
            } catch (error: Exception) {
                VisionStateStore.reset(
                    this@ScreenAnalyzerService,
                    "تعذر تحليل الإطار: " + (error.message ?: "خطأ بصري")
                )
            } finally {
                image.close()
            }
        }, workerHandler)

        virtualDisplay = newProjection.createVirtualDisplay(
            "Q-Lens-Quotex",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            workerHandler
        )

        VisionStateStore.write(
            this,
            true,
            "مشاركة الشاشة بدأت؛ افتح Quotex وأبقِ الرسم البياني ظاهراً",
            0,
            IndicatorEngine.waitDecision("بانتظار إطار شاشة صالح", 0)
        )
        showOverlay()
    }

    private fun recreateVirtualDisplay(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || projection == null) return
        val metrics = resources.displayMetrics
        val density = metrics.densityDpi
        virtualDisplay?.resize(width, height, density)
        imageReader?.close()
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            processLatestImage(reader)
        }, workerHandler)
        virtualDisplay?.setSurface(imageReader?.surface)
    }

    private fun processLatestImage(reader: ImageReader) {
        val image = reader.acquireLatestImage() ?: return
        try {
            val now = System.currentTimeMillis()
            if (now - lastFrameAt < 850L) return
            lastFrameAt = now
            val bitmap = imageToBitmap(image) ?: return
            try {
                val analysis = ChartVisionAnalyzer.analyze(bitmap)
                val status = if (analysis.detectedCandles < 41) {
                    "الشموع المكتشفة: " + analysis.detectedCandles + "؛ وسّع الرسم لإظهار 41 شمعة"
                } else {
                    "تحليل بصري مباشر"
                }
                VisionStateStore.write(this, true, status, analysis.detectedCandles, analysis.decision)
                mainHandler.post { updateOverlay(analysis) }
            } finally {
                bitmap.recycle()
            }
        } finally {
            image.close()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        if (pixelStride <= 0 || rowStride <= 0) return null
        val rowPadding = (rowStride - pixelStride * image.width) / pixelStride
        val paddedWidth = image.width + rowPadding
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        val buffer = plane.buffer
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        if (cropped !== padded) padded.recycle()
        return cropped
    }

    private fun showOverlay() {
        if (!Settings.canDrawOverlays(this)) return
        if (overlay == null) {
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(12, 9, 12, 9)
                background = GradientDrawable().apply {
                    setColor(android.graphics.Color.rgb(12, 20, 32))
                    cornerRadius = 16f
                    setStroke(2, android.graphics.Color.rgb(46, 190, 170))
                }
            }

            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val title = TextView(this).apply {
                text = "Q-LENS  •  LIVE"
                textSize = 10f
                setTextColor(android.graphics.Color.rgb(46, 220, 190))
            }
            val close = Button(this).apply {
                text = "×"
                textSize = 13f
                setTextColor(android.graphics.Color.WHITE)
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                setOnClickListener { hideOverlay() }
            }
            header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            header.addView(close, LinearLayout.LayoutParams(34, 30))
            root.addView(header)

            signalText = TextView(this).apply {
                text = "WAIT"
                textSize = 21f
                setTextColor(android.graphics.Color.WHITE)
            }
            root.addView(signalText)

            detailsText = TextView(this).apply {
                textSize = 10f
                setTextColor(android.graphics.Color.LTGRAY)
            }
            root.addView(detailsText)

            reasonText = TextView(this).apply {
                textSize = 9f
                setTextColor(android.graphics.Color.rgb(255, 202, 120))
                maxLines = 2
            }
            root.addView(reasonText)

            overlay = root
            overlayParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                x = 14
                y = 210
            }
        }

        try {
            if (overlay?.parent == null) {
                windowManager?.addView(overlay, overlayParams)
            }
        } catch (_: Exception) { }
    }

    private fun updateOverlay(analysis: VisionAnalysis) {
        val decision = analysis.decision
        val currentSignal = decision.signal
        signalText?.text = currentSignal
        signalText?.setTextColor(
            when (currentSignal) {
                "UP" -> android.graphics.Color.rgb(65, 220, 145)
                "DOWN" -> android.graphics.Color.rgb(255, 100, 110)
                else -> android.graphics.Color.rgb(255, 200, 105)
            }
        )
        detailsText?.text = "Candles " + analysis.detectedCandles +
            "  •  RSI " + (decision.rsi?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "—") +
            "\n" + decision.emaTrend + " EMA9/21  •  " + decision.macdTrend + " MACD"
        reasonText?.text = decision.reason
        showOverlay()
    }

    private fun hideOverlay() {
        try {
            if (overlay?.parent != null) windowManager?.removeView(overlay)
        } catch (_: Exception) { }
        overlay = null
        signalText = null
        detailsText = null
        reasonText = null
    }

    private fun stopSession(removeNotification: Boolean) {
        if (shuttingDown) return
        shuttingDown = true

        try { virtualDisplay?.release() } catch (_: Exception) { }
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Exception) { }
        imageReader = null

        val activeProjection = projection
        projection = null
        try {
            activeProjection?.unregisterCallback(projectionCallback)
            activeProjection?.stop()
        } catch (_: Exception) { }

        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null
        hideOverlay()

        if (removeNotification) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        shuttingDown = false
    }

    override fun onDestroy() {
        VisionStateStore.reset(this, "تم إيقاف خدمة تحليل الشاشة")
        stopSession(removeNotification = true)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
