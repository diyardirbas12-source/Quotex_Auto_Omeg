package com.quotexauto.omega

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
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
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.ceil
import kotlin.math.min

class LiveAnalyzerService : Service() {
    companion object {
        const val ACTION_START = "com.quotexauto.livemax.START_CAPTURE"
        const val ACTION_STOP = "com.quotexauto.livemax.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        private const val NOTIFICATION_ID = 6201
        private const val CHANNEL_ID = "q_engine_live_analysis"
        private const val FRAME_INTERVAL_MS = 850L
    }

    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null
    private var projection: MediaProjection? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var overlay: LiveFloatingOverlay? = null
    private var lastFrameAt = 0L
    private var activeMinute = -1L
    private var candidateKey: String? = null
    private var candidateReads = 0
    private var lockedSignal: LockedSignal? = null
    private var isCleaning = false

    private data class LockedSignal(
        val direction: String,
        val engineName: String,
        val score: Int,
        val regime: String,
        val reason: String,
        val minuteBucket: Long
    )

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            worker?.post {
                stopCapture("أوقفت مشاركة الشاشة من إشعار Android.")
                stopSelf()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        workerThread = HandlerThread("q-engine-frame-reader").also { it.start() }
        worker = Handler(workerThread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture("تم إيقاف التحليل.")
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val permissionData = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA) as? Intent
        }
        if (resultCode == 0 || permissionData == null) {
            LiveStateStore.setRunning(this, false, "لم يصل تصريح تسجيل الشاشة من Android.")
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            startCapture(resultCode, permissionData)
        } catch (error: Exception) {
            LiveStateStore.setRunning(this, false, "تعذر بدء الالتقاط: " + (error.message ?: "خطأ غير معروف"))
            stopCapture("تعذر بدء التحليل.")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, permissionData: Intent) {
        stopCapture("إعادة تهيئة الالتقاط.")
        isCleaning = false
        startForegroundNotification()

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mediaProjection = manager.getMediaProjection(resultCode, permissionData)
            ?: throw IllegalStateException("MediaProjection token unavailable")
        projection = mediaProjection
        val analysisHandler = worker ?: throw IllegalStateException("Analysis handler unavailable")
        mediaProjection.registerCallback(projectionCallback, analysisHandler)

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val screenWidth = metrics.widthPixels.coerceAtLeast(320)
        val screenHeight = metrics.heightPixels.coerceAtLeast(320)
        val density = metrics.densityDpi.coerceAtLeast(120)

        val reader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        virtualDisplay = mediaProjection.createVirtualDisplay(
            "Q-ENGINE-LIVE-CAPTURE",
            screenWidth,
            screenHeight,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            worker
        )
        reader.setOnImageAvailableListener({ source -> processFrame(source) }, analysisHandler)

        overlay = LiveFloatingOverlay(this) {
            stopCapture("أغلقت النافذة العائمة.")
            stopSelf()
        }.also { it.show() }

        activeMinute = -1L
        candidateKey = null
        candidateReads = 0
        lockedSignal = null
        lastFrameAt = 0L
        LiveStateStore.setRunning(this, true, "LIVE: انتظار أول إطار واضح من شارت Quotex.")
    }

    private fun startForegroundNotification() {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Q-ENGINE live screen analysis",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Visible Android notification for user-enabled screen analysis"
                    setShowBadge(false)
                }
            )
        }
        val openApp = PendingIntent.getActivity(
            this,
            6201,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Q-ENGINE LIVE is analyzing")
            .setContentText("Screen capture is active. No account login or automatic trades.")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(openApp)
            .build()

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

    private fun processFrame(source: ImageReader) {
        val image = try {
            source.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return

        var rawBitmap: Bitmap? = null
        var scaledBitmap: Bitmap? = null
        try {
            val nowElapsed = SystemClock.elapsedRealtime()
            if (nowElapsed - lastFrameAt < FRAME_INTERVAL_MS) return
            lastFrameAt = nowElapsed

            rawBitmap = imageToBitmap(image) ?: return
            val scale = min(
                1.0,
                min(720.0 / rawBitmap.width.toDouble(), 1280.0 / rawBitmap.height.toDouble())
            )
            scaledBitmap = if (scale < 0.999) {
                Bitmap.createScaledBitmap(
                    rawBitmap,
                    (rawBitmap.width * scale).toInt().coerceAtLeast(160),
                    (rawBitmap.height * scale).toInt().coerceAtLeast(120),
                    true
                )
            } else rawBitmap

            val defaultRight = if (scaledBitmap.width > scaledBitmap.height) 0.76f else 0.96f
            val rightEdge = LiveStateStore.getRoiRight(this, defaultRight)
            val read = CandleVision.extract(scaledBitmap, rightEdge)
            val report = LiveAnalysisEngine.evaluate(read.candles, read.visualQuality)
            publishDecision(report, read)
        } catch (error: Exception) {
            val current = LiveStateStore.read(this)
            val state = current.copy(
                signal = "WAIT",
                score = 0,
                locked = false,
                reason = "خطأ في تحليل الإطار: " + (error.message ?: "تحقق من منطقة الشارت."),
                lastFrameMillis = System.currentTimeMillis()
            )
            LiveStateStore.write(this, state)
            overlay?.update(state)
        } finally {
            if (scaledBitmap != null && scaledBitmap !== rawBitmap) scaledBitmap.recycle()
            rawBitmap?.recycle()
            image.close()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        return try {
            val plane = image.planes.firstOrNull() ?: return null
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            if (pixelStride <= 0 || rowStride <= 0) return null
            val paddedWidth = rowStride / pixelStride
            val buffer = plane.buffer
            buffer.rewind()
            val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(buffer)
            if (paddedWidth == image.width) padded
            else Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also { padded.recycle() }
        } catch (_: Exception) {
            null
        }
    }

    private fun publishDecision(report: EngineReport, read: CandleReadResult) {
        val now = System.currentTimeMillis()
        val minuteBucket = now / 60_000L
        if (minuteBucket != activeMinute) {
            activeMinute = minuteBucket
            candidateKey = null
            candidateReads = 0
            lockedSignal = null
        }

        val remainingMillis = 60_000L - (now % 60_000L)
        val remainingSeconds = ceil(remainingMillis / 1_000.0).toInt().coerceIn(0, 60)
        val existingLock = lockedSignal
        val state = if (existingLock != null && existingLock.minuteBucket == minuteBucket) {
            LiveUiState(
                running = true,
                signal = existingLock.direction,
                score = existingLock.score,
                engineName = existingLock.engineName,
                regime = existingLock.regime,
                reason = "إشارة مثبتة لهذه الدقيقة. " + existingLock.reason,
                candleCount = report.candleCount,
                quality = read.visualQuality.toFloat(),
                remainingSeconds = remainingSeconds,
                locked = true,
                lastFrameMillis = now,
                roi = read.roiDescription
            )
        } else {
            val candidateExists = report.signal in setOf("CALL", "PUT") &&
                report.strengthScore >= LiveAnalysisEngine.MINIMUM_SCORE &&
                read.candles.size >= 25

            if (candidateExists) {
                val key = report.engineName + "|" + report.signal
                if (key == candidateKey) candidateReads++ else {
                    candidateKey = key
                    candidateReads = 1
                }
                if (candidateReads >= 2 && remainingMillis > 5_000L) {
                    val lock = LockedSignal(
                        direction = report.signal,
                        engineName = report.engineName,
                        score = report.strengthScore,
                        regime = report.regime.label,
                        reason = report.reason,
                        minuteBucket = minuteBucket
                    )
                    lockedSignal = lock
                    LiveUiState(
                        running = true,
                        signal = lock.direction,
                        score = lock.score,
                        engineName = lock.engineName,
                        regime = lock.regime,
                        reason = "إشارة مثبتة حتى نهاية الدقيقة الحالية. " + lock.reason,
                        candleCount = report.candleCount,
                        quality = read.visualQuality.toFloat(),
                        remainingSeconds = remainingSeconds,
                        locked = true,
                        lastFrameMillis = now,
                        roi = read.roiDescription
                    )
                } else {
                    LiveUiState(
                        running = true,
                        signal = "WAIT",
                        score = report.strengthScore,
                        engineName = report.engineName,
                        regime = report.regime.label,
                        reason = if (remainingMillis <= 5_000L) {
                            "WAIT: بقي أقل من 5 ثوانٍ؛ لن أثبّت إشارة متأخرة."
                        } else {
                            "تأكيد ثبات الإعداد: " + candidateReads + "/2 قراءات متتالية. " + report.reason
                        },
                        candleCount = report.candleCount,
                        quality = read.visualQuality.toFloat(),
                        remainingSeconds = remainingSeconds,
                        locked = false,
                        lastFrameMillis = now,
                        roi = read.roiDescription
                    )
                }
            } else {
                candidateKey = null
                candidateReads = 0
                LiveUiState(
                    running = true,
                    signal = "WAIT",
                    score = report.strengthScore,
                    engineName = report.engineName,
                    regime = report.regime.label,
                    reason = report.reason,
                    candleCount = report.candleCount,
                    quality = read.visualQuality.toFloat(),
                    remainingSeconds = remainingSeconds,
                    locked = false,
                    lastFrameMillis = now,
                    roi = read.roiDescription
                )
            }
        }

        LiveStateStore.write(this, state)
        overlay?.update(state)
    }

    private fun stopCapture(message: String) {
        if (isCleaning) return
        isCleaning = true
        try {
            imageReader?.setOnImageAvailableListener(null, null)
            virtualDisplay?.release()
            virtualDisplay = null
            imageReader?.close()
            imageReader = null
            val activeProjection = projection
            projection = null
            if (activeProjection != null) {
                try { activeProjection.unregisterCallback(projectionCallback) } catch (_: Exception) { }
                try { activeProjection.stop() } catch (_: Exception) { }
            }
            overlay?.remove()
            overlay = null
            LiveStateStore.setRunning(this, false, message)
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) { }
        isCleaning = false
    }

    override fun onDestroy() {
        stopCapture("تم إيقاف خدمة التحليل.")
        workerThread?.quitSafely()
        workerThread = null
        worker = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
