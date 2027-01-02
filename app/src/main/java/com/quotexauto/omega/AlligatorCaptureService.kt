package com.quotexauto.omega

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Typeface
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
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.TextView

class AlligatorCaptureService : Service() {
    companion object {
        const val ACTION_START = "com.quotexauto.fivestrat.START"
        const val ACTION_STOP = "com.quotexauto.fivestrat.STOP"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_DATA = "projection_data"
        private const val CHANNEL_ID = "alligator_capture"
        private const val NOTIFICATION_ID = 7401
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private var overlay: TextView? = null
    private var windowManager: WindowManager? = null
    private var lastAnalysisElapsed = 0L
    private var lastProcessedFingerprint = ""
    private var lockedBarDecision: FiveStrategyDecision? = null
    private var lastSignalDirection = AlligatorDirection.WAIT
    private var lastSignalMinuteId = Long.MIN_VALUE
    private var lastSignalAt = 0L
    private var currentMode = AlligatorMode.FREQUENT

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopCapture()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCapture()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                startForegroundCompat()
                startCapture(intent)
            }
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Five Strategy Quotex", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val notification: Notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Five Strategy Quotex يعمل")
                .setContentText("تحليل محلي لشاشة مخطط M1")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(openApp)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Alligator Quotex يعمل")
                .setContentText("تحليل محلي لشاشة مخطط M1")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(openApp)
                .setOngoing(true)
                .build()
        }
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun readProjectionIntent(source: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= 33) {
            source.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            source.getParcelableExtra(EXTRA_DATA)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startCapture(startIntent: Intent) {
        stopCapture()
        val resultCode = startIntent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data = readProjectionIntent(startIntent)
        if (data == null || resultCode == 0) {
            AlligatorStateStore.reset(this, "لم تصل موافقة MediaProjection؛ أعد منح صلاحية مشاركة الشاشة.")
            stopSelf()
            return
        }

        try {
            currentMode = AlligatorStateStore.read(this).mode
            worker = HandlerThread("alligator-screen-reader").also { it.start() }
            handler = Handler(worker!!.looper)
            val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = projectionManager.getMediaProjection(resultCode, data)
            val metrics = DisplayMetrics()
            windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            @Suppress("DEPRECATION")
            windowManager?.defaultDisplay?.getRealMetrics(metrics)
            if (metrics.widthPixels <= 0 || metrics.heightPixels <= 0) {
                metrics.widthPixels = resources.displayMetrics.widthPixels
                metrics.heightPixels = resources.displayMetrics.heightPixels
                metrics.densityDpi = resources.displayMetrics.densityDpi
            }

            val reader = ImageReader.newInstance(
                metrics.widthPixels,
                metrics.heightPixels,
                PixelFormat.RGBA_8888,
                2
            )
            imageReader = reader
            projection?.registerCallback(projectionCallback, handler)
            reader.setOnImageAvailableListener({ source ->
                val elapsed = SystemClock.elapsedRealtime()
                if (elapsed - lastAnalysisElapsed < 900L) {
                    source.acquireLatestImage()?.close()
                    return@setOnImageAvailableListener
                }
                lastAnalysisElapsed = elapsed
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val bitmap = imageToBitmap(image)
                    if (bitmap != null) {
                        analyzeFrame(bitmap)
                        bitmap.recycle()
                    } else {
                        updateState(AlligatorUiState(
                            active = true,
                            reason = "تعذّر تحويل إطار الشاشة إلى صورة قابلة للتحليل.",
                            updatedAt = System.currentTimeMillis()
                        ))
                    }
                } catch (error: Exception) {
                    updateState(AlligatorUiState(
                        active = true,
                        reason = "خطأ في تحليل الإطار: " + (error.message ?: "غير معروف"),
                        updatedAt = System.currentTimeMillis()
                    ))
                } finally {
                    image.close()
                }
            }, handler)

            virtualDisplay = projection?.createVirtualDisplay(
                "AlligatorQuotexCapture",
                metrics.widthPixels,
                metrics.heightPixels,
                metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
            if (virtualDisplay == null) {
                AlligatorStateStore.reset(this, "تعذّر إنشاء جلسة التقاط الشاشة.")
                stopCapture()
                stopSelf()
                return
            }
            addOverlayIfAllowed()
            updateState(AlligatorUiState(
                active = true,
                reason = "الاتصال جاهز؛ افتح مخطط Quotex M1 وانتظر قراءة الشموع.",
                mode = currentMode,
                updatedAt = System.currentTimeMillis()
            ))
        } catch (error: Exception) {
            AlligatorStateStore.reset(this, "فشل بدء الالتقاط: " + (error.message ?: "تحقق من صلاحيات الشاشة."))
            stopCapture()
            stopSelf()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        if (pixelStride < 4 || rowStride <= 0) return null
        val width = image.width
        val height = image.height
        val buffer = plane.buffer
        val requiredBytes = (height - 1) * rowStride + (width - 1) * pixelStride + 4
        if (buffer.limit() < requiredBytes) return null

        // ImageReader was requested as RGBA_8888. Decode channels explicitly
        // instead of copying raw bytes into ARGB_8888 (which can swap red/blue).
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val rowOffset = y * rowStride
            for (x in 0 until width) {
                val offset = rowOffset + x * pixelStride
                val red = buffer.get(offset).toInt() and 0xFF
                val green = buffer.get(offset + 1).toInt() and 0xFF
                val blue = buffer.get(offset + 2).toInt() and 0xFF
                val alpha = buffer.get(offset + 3).toInt() and 0xFF
                pixels[y * width + x] = android.graphics.Color.argb(alpha, red, green, blue)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun analyzeFrame(bitmap: Bitmap) {
        currentMode = AlligatorStateStore.read(this).mode
        val vision = CandleVision.extract(bitmap, ChartRegionStore.read(this))
        if (vision.candles.size < FiveStrategyCoordinator.MIN_CANDLES + 1) {
            updateState(AlligatorUiState(
                active = true,
                reason = vision.reason,
                candleCount = vision.candles.size,
                mode = currentMode,
                updatedAt = System.currentTimeMillis()
            ))
            return
        }

        // Exclude the rightmost candle because it may still be forming.
        val closed = vision.candles.dropLast(1)
        val decision = FiveStrategyCoordinator.evaluate(closed, currentMode)
        val now = System.currentTimeMillis()
        val fingerprint = closed.takeLast(4).joinToString("|") { candle ->
            String.format(
                java.util.Locale.US, "%.3f,%.3f,%.3f,%.3f",
                candle.open, candle.high, candle.low, candle.close
            )
        }

        // Lock the decision to the latest closed-bar fingerprint. Repeated screen
        // frames cannot make a published CALL/PUT flicker into WAIT.
        val visibleDecision: FiveStrategyDecision
        if (fingerprint == lastProcessedFingerprint && lockedBarDecision != null) {
            visibleDecision = lockedBarDecision!!
        } else {
            var nextDecision = decision
            val minuteId = now / 60_000L
            val sameDirectionTooSoon = decision.hasSignal &&
                decision.direction == lastSignalDirection &&
                lastSignalMinuteId != Long.MIN_VALUE &&
                minuteId - lastSignalMinuteId < 2L
            if (sameDirectionTooSoon) {
                nextDecision = decision.copy(
                    direction = AlligatorDirection.WAIT,
                    score = 0,
                    reason = "تم تثبيت WAIT: توجد إشارة سابقة في الاتجاه نفسه ضمن آخر دقيقتين."
                )
            }
            if (nextDecision.hasSignal) {
                lastSignalDirection = nextDecision.direction
                lastSignalMinuteId = minuteId
                lastSignalAt = now
            }
            lastProcessedFingerprint = fingerprint
            lockedBarDecision = nextDecision
            visibleDecision = nextDecision
        }

        updateState(AlligatorUiState(
            active = true,
            direction = visibleDecision.direction,
            score = visibleDecision.score,
            pattern = visibleDecision.strategyName + " • " + visibleDecision.setup,
            mouthState = visibleDecision.regime.label,
            reason = visibleDecision.reason,
            candleCount = closed.size,
            mode = currentMode,
            updatedAt = now,
            lastSignalAt = lastSignalAt
        ))
    }

    private fun updateState(state: AlligatorUiState) {
        AlligatorStateStore.write(this, state)
        mainHandler.post { updateOverlay(state) }
    }

    private fun addOverlayIfAllowed() {
        if (!Settings.canDrawOverlays(this) || overlay != null) return
        val manager = windowManager ?: return
        val view = TextView(this).apply {
            text = "ALLIGATOR  •  WAIT"
            setTextColor(android.graphics.Color.WHITE)
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(16, 11, 16, 11)
            background = GradientDrawable().apply {
                setColor(android.graphics.Color.argb(235, 13, 23, 35))
                cornerRadius = 24f
                setStroke(2, android.graphics.Color.rgb(57, 213, 189))
            }
            isClickable = false
        }
        val params = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) LayoutParams.TYPE_APPLICATION_OVERLAY
            else LayoutParams.TYPE_PHONE,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 14
            y = 110
        }
        try {
            manager.addView(view, params)
            overlay = view
        } catch (_: Exception) {
            overlay = null
        }
    }

    private fun updateOverlay(state: AlligatorUiState) {
        val view = overlay ?: return
        val direction = when (state.direction) {
            AlligatorDirection.CALL -> "CALL  ↑"
            AlligatorDirection.PUT -> "PUT  ↓"
            AlligatorDirection.WAIT -> "WAIT"
        }
        view.text = "FIVE  •  " + state.pattern.substringBefore(" • ") + "  •  " + direction + "  •  " + state.score + "/100"
        val color = when (state.direction) {
            AlligatorDirection.CALL -> android.graphics.Color.rgb(45, 205, 143)
            AlligatorDirection.PUT -> android.graphics.Color.rgb(255, 91, 107)
            AlligatorDirection.WAIT -> android.graphics.Color.rgb(255, 197, 107)
        }
        (view.background as? GradientDrawable)?.setStroke(2, color)
    }

    private fun stopCapture() {
        try { virtualDisplay?.release() } catch (_: Exception) { }
        virtualDisplay = null
        try { imageReader?.setOnImageAvailableListener(null, null) } catch (_: Exception) { }
        try { imageReader?.close() } catch (_: Exception) { }
        imageReader = null
        try { projection?.unregisterCallback(projectionCallback) } catch (_: Exception) { }
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
        val oldOverlay = overlay
        overlay = null
        if (oldOverlay != null) {
            mainHandler.post { try { windowManager?.removeView(oldOverlay) } catch (_: Exception) { } }
        }
        try { worker?.quitSafely() } catch (_: Exception) { }
        worker = null
        handler = null
        lastAnalysisElapsed = 0L
        AlligatorStateStore.write(
            this,
            AlligatorStateStore.read(this).copy(
                active = false,
                direction = AlligatorDirection.WAIT,
                score = 0,
                pattern = "",
                reason = "تم إيقاف تحليل الشاشة.",
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    override fun onDestroy() {
        stopCapture()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
