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
import android.view.MotionEvent
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.TextView

class ChartCaptureService : Service() {
    companion object {
        const val ACTION_START = "com.quotexauto.fivestrat.START"
        const val ACTION_STOP = "com.quotexauto.fivestrat.STOP"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_DATA = "projection_data"
        private const val CHANNEL_ID = "independent_strategy_capture"
        private const val NOTIFICATION_ID = 7401
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private var overlay: TextView? = null
    private var overlayParams: LayoutParams? = null
    private var windowManager: WindowManager? = null
    private var lastAnalysisElapsed = 0L
    private var lastProcessedFingerprint = ""
    private var lockedBarDecision: FiveStrategyDecision? = null
    private var lockedGuardStatus = "بانتظار تقييم الفرصة"
    private var overlapAuditSummary = "لم ينفذ التدقيق التاريخي بعد"
    private var lastOverlapAuditElapsed = 0L
    private var lastSignalAt = 0L
    private var currentMode = SignalMode.ACTIVE
    private var screenClockReader: QuotexScreenClockReader? = null
    private val clockSynchronizer = QuotexClockSynchronizer()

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
                NotificationChannel(CHANNEL_ID, "Fifteen Independent Strategies Quotex", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val notification: Notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Fifteen Independent Strategies Quotex يعمل")
                .setContentText("تحليل محلي لشاشة مخطط M1")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(openApp)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Chart Quotex يعمل")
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
            SignalStateStore.reset(this, "لم تصل موافقة MediaProjection؛ أعد منح صلاحية مشاركة الشاشة.")
            stopSelf()
            return
        }

        try {
            val savedState = SignalStateStore.read(this)
            currentMode = savedState.mode
            lastSignalAt = savedState.lastSignalAt
            overlapAuditSummary = savedState.overlapAuditSummary
            lastOverlapAuditElapsed = 0L
            lastProcessedFingerprint = ""
            lockedBarDecision = null
            lockedGuardStatus = "تم تشغيل حارس منع التكرار والتعارض."
            clockSynchronizer.reset()
            screenClockReader = runCatching { QuotexScreenClockReader() }.getOrNull()
            worker = HandlerThread("fifteen-strategy-screen-reader").also { it.start() }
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
                        updateState(SignalUiState(
                            active = true,
                            reason = "تعذّر تحويل إطار الشاشة إلى صورة قابلة للتحليل.",
                            updatedAt = System.currentTimeMillis()
                        ))
                    }
                } catch (error: Exception) {
                    updateState(SignalUiState(
                        active = true,
                        reason = "خطأ في تحليل الإطار: " + (error.message ?: "غير معروف"),
                        updatedAt = System.currentTimeMillis()
                    ))
                } finally {
                    image.close()
                }
            }, handler)

            virtualDisplay = projection?.createVirtualDisplay(
                "ChartQuotexCapture",
                metrics.widthPixels,
                metrics.heightPixels,
                metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
            if (virtualDisplay == null) {
                SignalStateStore.reset(this, "تعذّر إنشاء جلسة التقاط الشاشة.")
                stopCapture()
                stopSelf()
                return
            }
            addOverlayIfAllowed()
            updateState(SignalUiState(
                active = true,
                reason = "الاتصال جاهز؛ افتح مخطط Quotex M1 وانتظر قراءة الشموع.",
                mode = currentMode,
                updatedAt = System.currentTimeMillis()
            ))
        } catch (error: Exception) {
            SignalStateStore.reset(this, "فشل بدء الالتقاط: " + (error.message ?: "تحقق من صلاحيات الشاشة."))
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
        val requestedMode = SignalStateStore.read(this).mode
        if (requestedMode != currentMode) {
            currentMode = requestedMode
            // A sensitivity change must force one fresh evaluation of the same
            // closed candles; otherwise the prior locked signal/timing survives.
            lastProcessedFingerprint = ""
            lockedBarDecision = null
            lockedGuardStatus = "تغير وضع الحساسية؛ أُعيد تقييم الشموع المغلقة."
        }
        val frameElapsed = SystemClock.elapsedRealtime()
        val rawClock = runCatching { screenClockReader?.read(bitmap) }.getOrNull()
        val clockSnapshot = clockSynchronizer.observe(
            rawClock?.clockText,
            rawClock?.countdownText,
            frameElapsed
        )
        // Prefer the explicit UTC marker read beside the on-screen Quotex clock.
        // The manual profile confirmation remains as a fallback if OCR misses the marker.
        val utcConfirmed = SignalStateStore.isQuotexUtcConfirmed(this) ||
            rawClock?.utcLabelDetected == true

        val vision = CandleVision.extract(bitmap, ChartRegionStore.read(this))
        if (vision.candles.size < FiveStrategyCoordinator.MIN_CANDLES + 1) {
            lastProcessedFingerprint = ""
            lockedBarDecision = null
            lockedGuardStatus = "الحارس ينتظر شموعاً كافية وصالحة."
            updateState(SignalUiState(
                active = true,
                reason = vision.reason,
                candleCount = (vision.candles.size - 1).coerceAtLeast(0),
                detectedCandleCount = vision.candles.size,
                mode = currentMode,
                guardStatus = lockedGuardStatus,
                entryTimingTitle = "وقت الدخول: لا توجد إشارة",
                entryTimingDetail = "لا تتوفر شموع مكتملة كافية. " + clockSnapshot.reason,
                platformClockText = clockSnapshot.platformClockText,
                clockSyncStatus = clockSnapshot.statusLabel +
                    if (utcConfirmed) " • UTC مؤكد" else " • UTC غير مؤكد",
                updatedAt = System.currentTimeMillis(),
                lastSignalAt = lastSignalAt
            ))
            return
        }

        // Exclude the rightmost candle because it may still be forming.
        val closed = vision.candles.dropLast(1)
        val now = System.currentTimeMillis()

        // Do not start the strategy router until the visible Quotex clock and
        // M1 countdown agree across consecutive captures and UTC is confirmed.
        // Screen candles may be counted for diagnostics while this gate is closed.
        if (!M1EntryTiming.canAnalyze(clockSnapshot, utcConfirmed)) {
            lastProcessedFingerprint = ""
            lockedBarDecision = null
            lockedGuardStatus = "المحركات متوقفة حتى مزامنة ساعة Quotex UTC."
            val clockPresentation = M1EntryTiming.present(clockSnapshot, utcConfirmed)
            updateState(SignalUiState(
                active = true,
                direction = SignalDirection.WAIT,
                score = 0,
                pattern = "WAIT — UTC SYNC REQUIRED",
                mouthState = "بانتظار مزامنة ساعة Quotex",
                reason = clockPresentation.detail,
                candleCount = closed.size,
                detectedCandleCount = vision.candles.size,
                platformClockText = clockSnapshot.platformClockText,
                clockSyncStatus = clockSnapshot.statusLabel +
                    if (utcConfirmed) " • UTC مؤكد" else " • UTC غير مؤكد",
                mode = currentMode,
                updatedAt = now,
                lastSignalAt = lastSignalAt,
                guardStatus = lockedGuardStatus,
                overlapAuditSummary = overlapAuditSummary,
                entryTimingTitle = clockPresentation.title,
                entryTimingDetail = clockPresentation.detail
            ))
            return
        }
        // Bit-stable OHLC fingerprint: avoids the old three-decimal rounding
        // collision when symbols have small price increments.
        val fingerprint = closed.takeLast(6).joinToString("|") { candle ->
            listOf(candle.open, candle.high, candle.low, candle.close)
                .joinToString(",") { java.lang.Double.doubleToLongBits(it).toString() }
        }

        // Only this one routed engine decision reaches the live overlap guard.
        // Other engines are never queried for entry signals on the live candle.
        val visibleDecision: FiveStrategyDecision
        if (fingerprint == lastProcessedFingerprint && lockedBarDecision != null) {
            visibleDecision = lockedBarDecision!!
        } else {
            val rawDecision = FiveStrategyCoordinator.evaluate(closed, currentMode)
            val guarded = StrategyOverlapGuard.applyAndStore(this, rawDecision, closed, now)
            visibleDecision = guarded.decision
            lockedGuardStatus = guarded.status.label
            // Lock the entry window once per new closed-candle fingerprint.
            // Repeated frames only count down; they cannot reopen an expired setup.
            if (visibleDecision.hasSignal) lastSignalAt = now

            // Run pairwise overlap diagnostics on historical closed bars only.
            // Throttle to once per 10 minutes to protect mid-range phone resources.
            val elapsed = SystemClock.elapsedRealtime()
            if (lastOverlapAuditElapsed == 0L ||
                elapsed - lastOverlapAuditElapsed >= 10 * 60 * 1000L
            ) {
                val report = StrategyOverlapAudit.audit(closed.takeLast(120), maximumBars = 120)
                val strongestPair = report.pairwise.firstOrNull()
                val pairText = strongestPair?.let {
                    it.firstEngine + " / " + it.secondEngine + " (" +
                        (it.jaccard * 100.0).toInt() + "%)"
                } ?: "لا يوجد تداخل مرصود"
                overlapAuditSummary =
                    "فحص " + report.barsAnalyzed + " شمعة تاريخية؛ " +
                        report.totalSignals + " إشارة مستقلة؛ " +
                        report.barsWithMultipleSignals + " شمعة بتكرار؛ " +
                        report.barsWithDirectionConflict + " تعارض اتجاه؛ أعلى تداخل: " + pairText
                lastOverlapAuditElapsed = elapsed
            }

            lastProcessedFingerprint = fingerprint
            lockedBarDecision = visibleDecision
        }

        val timing = M1EntryTiming.present(clockSnapshot, utcConfirmed)

        updateState(SignalUiState(
            active = true,
            direction = visibleDecision.direction,
            score = visibleDecision.score,
            pattern = visibleDecision.strategyName + " • " + visibleDecision.setup,
            mouthState = visibleDecision.regime.label,
            reason = visibleDecision.reason,
            candleCount = closed.size,
            detectedCandleCount = vision.candles.size,
            platformClockText = clockSnapshot.platformClockText,
            clockSyncStatus = clockSnapshot.statusLabel +
                if (utcConfirmed) " • UTC مؤكد" else " • UTC غير مؤكد",
            mode = currentMode,
            updatedAt = now,
            lastSignalAt = lastSignalAt,
            guardStatus = lockedGuardStatus,
            overlapAuditSummary = overlapAuditSummary,
            entryTimingTitle = timing.title,
            entryTimingDetail = timing.detail
        ))
    }

    private fun updateState(state: SignalUiState) {
        SignalStateStore.write(this, state)
        mainHandler.post { updateOverlay(state) }
    }

    private fun addOverlayIfAllowed() {
        if (!Settings.canDrawOverlays(this) || overlay != null) return
        val manager = windowManager ?: return
        val view = TextView(this).apply {
            text = "15 ENGINES  •  WAIT"
            setTextColor(android.graphics.Color.WHITE)
            textSize = 11f
            maxLines = 5
            maxWidth = 620
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(16, 11, 16, 11)
            background = GradientDrawable().apply {
                setColor(android.graphics.Color.argb(235, 13, 23, 35))
                cornerRadius = 24f
                setStroke(2, android.graphics.Color.rgb(57, 213, 189))
            }
            isClickable = false
        }
        val positionPrefs = getSharedPreferences("floating_signal_window", Context.MODE_PRIVATE)
        val params = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) LayoutParams.TYPE_APPLICATION_OVERLAY
            else LayoutParams.TYPE_PHONE,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = positionPrefs.getInt("x", 14).coerceAtLeast(0)
            y = positionPrefs.getInt("y", 110).coerceAtLeast(0)
        }

        var downRawX = 0f
        var downRawY = 0f
        var downWindowX = params.x
        var downWindowY = params.y
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downWindowX = params.x
                    downWindowY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    // With TOP|END gravity, a larger X offset moves the view left.
                    val maxX = (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0)
                    val maxY = (resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0)
                    params.x = (downWindowX - dx).coerceIn(0, maxX)
                    params.y = (downWindowY + dy).coerceIn(0, maxY)
                    runCatching { manager.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    positionPrefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
                    true
                }
                else -> false
            }
        }

        try {
            manager.addView(view, params)
            overlay = view
            overlayParams = params
        } catch (_: Exception) {
            overlay = null
            overlayParams = null
        }
    }

    private fun updateOverlay(state: SignalUiState) {
        val view = overlay ?: return
        val direction = when (state.direction) {
            SignalDirection.CALL -> "CALL  ↑"
            SignalDirection.PUT -> "PUT  ↓"
            SignalDirection.WAIT -> "WAIT"
        }
        val candleLine = "الشموع: " + state.detectedCandleCount +
            " مكتشفة • " + state.candleCount + " مكتملة"
        val detailLine = if (state.direction == SignalDirection.WAIT) {
            val reason = state.reason.trim()
            "سبب WAIT: " + if (reason.length > 58) reason.take(55) + "…" else reason
        } else {
            state.entryTimingTitle
        }
        val confirmedUtc = state.clockSyncStatus.contains("UTC مؤكد")
        val clockLabel = if (confirmedUtc) "QUOTEX UTC: " else "QUOTEX CLOCK: "
        val clockLine = clockLabel + state.platformClockText + " • " + state.clockSyncStatus
        view.text = "15 ENGINES  •  " + direction + "  •  " + state.score + "/100\n" +
            candleLine + "\n" + clockLine + "\n" + detailLine
        val color = when (state.direction) {
            SignalDirection.CALL -> android.graphics.Color.rgb(45, 205, 143)
            SignalDirection.PUT -> android.graphics.Color.rgb(255, 91, 107)
            SignalDirection.WAIT -> android.graphics.Color.rgb(255, 197, 107)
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
        overlayParams = null
        if (oldOverlay != null) {
            mainHandler.post { try { windowManager?.removeView(oldOverlay) } catch (_: Exception) { } }
        }
        try { worker?.quitSafely() } catch (_: Exception) { }
        try { screenClockReader?.close() } catch (_: Exception) { }
        screenClockReader = null
        clockSynchronizer.reset()
        worker = null
        handler = null
        lastAnalysisElapsed = 0L
        SignalStateStore.write(
            this,
            SignalStateStore.read(this).copy(
                active = false,
                direction = SignalDirection.WAIT,
                score = 0,
                candleCount = 0,
                detectedCandleCount = 0,
                platformClockText = "غير مقروءة",
                clockSyncStatus = "أوقف التحليل",
                pattern = "",
                reason = "تم إيقاف تحليل الشاشة.",
                entryTimingTitle = "وقت الدخول: لا توجد إشارة",
                entryTimingDetail = "أوقف التحليل؛ لم تعد الإشارة الحالية صالحة.",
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
