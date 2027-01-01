package com.quotexauto.omega

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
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
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class ScreenAnalyzerService : Service() {
    companion object {
        const val ACTION_START = "com.quotexauto.omega.START_SCREEN_ANALYSIS"
        const val ACTION_STOP = "com.quotexauto.omega.STOP_SCREEN_ANALYSIS"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_DATA = "projection_result_data"
        private const val NOTIFICATION_ID = 9421
        private const val CHANNEL_ID = "quotex_vision_capture"
        private const val FRAME_INTERVAL_MS = 300L
        private const val FRAME_STALE_MS = 5500L
        private const val MAX_CAPTURE_WIDTH = 1024
        private const val MAX_CAPTURE_HEIGHT = 2048
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastFrameAt = 0L
    private var lastAnalyzedAt = 0L
    private var captureStartedAt = 0L
    private var frameNumber = 0L
    private var analyzedFrameNumber = 0L
    private var lastVisualFingerprint: Long? = null
    private var captureRecoveryAttempts = 0
    private var lastCaptureRecoveryAt = 0L
    private var lastHealthSampleAt = 0L
    @Volatile private var lastDeviceHealthText = "لم تُقَس موارد الجهاز بعد."
    @Volatile private var recommendedFrameIntervalMs = FRAME_INTERVAL_MS
    private val captureFrameHistory = CaptureFrameHistory(capacity = 3)
    private var unchangedVisualFrames = 0
    private val captureLatencySamples = mutableListOf<Long>()
    private var lastCaptureLatencyMs = 0L
    private var maxCaptureLatencyMs = 0L
    private var metadataRecognizer: TextRecognizer? = null
    @Volatile private var metadataScanInFlight = false
    private var lastMetadataScanAt = 0L
    private var pairCandidate = ""
    private var pairCandidateHits = 0
    private var timeframeCandidate = ""
    private var timeframeCandidateHits = 0
    @Volatile private var pairConfirmedForSession = false
    @Volatile private var timeframeConfirmedForSession = false
    private var shuttingDown = false

    private var windowManager: WindowManager? = null
    private var overlay: LinearLayout? = null
    private var signalText: TextView? = null
    private var detailsText: TextView? = null
    private var reasonText: TextView? = null
    private var overlayBody: LinearLayout? = null
    private var overlayToggle: TextView? = null
    private var overlayExpanded = false
    private var overlayParams: WindowManager.LayoutParams? = null
    @Volatile private var overlayExclusionRegion: NormalizedScreenRegion? = null
    private val overlayRegionRefresh = Runnable { refreshOverlayExclusionRegion() }

    private val signalTimingGate = CandleCloseSignalGate()
    private val minuteClock = MonotonicMinuteClock()
    private val quotexClock = QuotexClockSynchronizer()
    private val chartMinuteAlignmentGuard = ChartMinuteAlignmentGuard()
    private var activeIntervalId = Long.MIN_VALUE
    private var activeStrategyId: String? = null
    private val minuteLatch = MinuteSignalLatch()
    private val preCloseStabilityGate = PreCloseSignalStabilityGate()
    private val entryConfirmationGate = EntryConfirmationGate()
    private var pendingEntryDecision: IndicatorDecision? = null
    private var pendingEntryTargetIntervalId: Long = Long.MIN_VALUE
    private var confirmedEntryIntervalId: Long = Long.MIN_VALUE
    private val forecastLatch = MinuteForecastLatch()
    @Volatile private var latchedDecision: IndicatorDecision? = null
    private var missedOpportunityMinutes = 0
    private var lastQualificationReason = "جارٍ تشغيل محرك مستقل واحد من كتالوج Q-ENGINE PRO MAX."

    private val watchdog = object : Runnable {
        override fun run() {
            if (projection == null || shuttingDown) return
            val elapsed = SystemClock.elapsedRealtime()
            val wallClockChanged = minuteClock.detectWallClockChange(
                System.currentTimeMillis(), elapsed
            )
            val now = minuteClock.now(elapsed)
            val message = when {
                lastFrameAt == 0L && now - captureStartedAt > FRAME_STALE_MS ->
                    "لم يصل أي إطار من Android؛ أوقف المشاركة وابدأها مجدداً واختر نافذة Quotex"
                lastFrameAt > 0L && now - lastFrameAt > FRAME_STALE_MS ->
                    "توقف تدفق إطارات الشاشة منذ أكثر من 5 ثوانٍ؛ تحقق من إذن المشاركة"
                else -> null
            }
            if (message != null) {
                val mayRecover = captureRecoveryAttempts < 3 &&
                    elapsed - lastCaptureRecoveryAt >= 8_000L &&
                    virtualDisplay != null && imageReader != null && workerHandler != null
                if (mayRecover) {
                    captureRecoveryAttempts++
                    lastCaptureRecoveryAt = elapsed
                    val displayMetrics = resources.displayMetrics
                    VisionStateStore.setStatus(
                        this@ScreenAnalyzerService, true,
                        message + "؛ محاولة استعادة الالتقاط " + captureRecoveryAttempts + "/3."
                    )
                    recreateVirtualDisplay(displayMetrics.widthPixels, displayMetrics.heightPixels)
                } else {
                    VisionStateStore.setStatus(this@ScreenAnalyzerService, true, message)
                    mainHandler.post { reasonText?.text = message }
                }
            } else if (wallClockChanged) {
                val warning = "تغيّرت ساعة الهاتف أثناء الجلسة؛ استمر عدّ الدقائق بالساعة الرتيبة المثبتة عند بدء الالتقاط. توقيت خادم Quotex غير متاح للتحقق."
                VisionStateStore.setStatus(this@ScreenAnalyzerService, true, warning)
                mainHandler.post { reasonText?.text = warning }
            }
            mainHandler.postDelayed(this, 2200L)
        }
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            mainHandler.post {
                if (!shuttingDown) {
                    VisionStateStore.reset(this@ScreenAnalyzerService, "أوقف Android مشاركة الشاشة أو سُحب الإذن")
                    stopSession(removeNotification = true)
                    stopSelf()
                }
            }
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            mainHandler.post {
                recreateVirtualDisplay(width, height)
                scheduleOverlayRegionRefresh()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                VisionStateStore.reset(this, "تم إيقاف التحليل بطلب المستخدم")
                stopSession(removeNotification = true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val data = readProjectionIntent(intent)
                if (data == null) {
                    VisionStateStore.reset(this, "لم يصل إذن التقاط الشاشة من Android")
                    stopSelf()
                    return START_NOT_STICKY
                }
                try {
                    if (projection != null) stopSession(removeNotification = false)
                    startCaptureForeground()
                    beginCapture(resultCode, data)
                } catch (error: Exception) {
                    val message = "تعذر بدء الالتقاط: " + (error.message ?: "خطأ غير معروف")
                    VisionStateStore.reset(this, message)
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
            .setContentText("استراتيجية واحدة مستقلة حسب حالة السوق على M1؛ لا تدمج المؤشرات ولا تنفذ صفقات.")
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

    private fun scaledCaptureConfig(
        width: Int,
        height: Int,
        densityDpi: Int
    ): Triple<Int, Int, Int> {
        if (width <= 0 || height <= 0 || densityDpi <= 0) return Triple(1, 1, 1)
        val scale = minOf(
            1.0,
            MAX_CAPTURE_WIDTH.toDouble() / width,
            MAX_CAPTURE_HEIGHT.toDouble() / height
        )
        return Triple(
            (width * scale).toInt().coerceAtLeast(1),
            (height * scale).toInt().coerceAtLeast(1),
            (densityDpi * scale).toInt().coerceAtLeast(1)
        )
    }

    private fun beginCapture(resultCode: Int, data: Intent) {
        if (!Settings.canDrawOverlays(this)) {
            throw IllegalStateException("امنح إذن الظهور فوق التطبيقات أولاً")
        }

        overlayExclusionRegion = null
        val metrics = resources.displayMetrics
        val sourceWidth = metrics.widthPixels
        val sourceHeight = metrics.heightPixels
        val (width, height, density) =
            scaledCaptureConfig(sourceWidth, sourceHeight, metrics.densityDpi)
        if (width <= 0 || height <= 0 || density <= 0) throw IllegalStateException("تعذر تحديد أبعاد الشاشة")

        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val newProjection = manager.getMediaProjection(resultCode, data)
            ?: throw IllegalStateException("رفض النظام إذن التقاط الشاشة")

        projection = newProjection
        newProjection.registerCallback(projectionCallback, mainHandler)

        workerThread = HandlerThread("QuotexVisionFrames").also { it.start() }
        workerHandler = Handler(workerThread!!.looper)

        // Initialize the monotonic epoch before the ImageReader listener can receive
        // its first frame on the worker thread.
        minuteClock.start(System.currentTimeMillis(), SystemClock.elapsedRealtime())
        captureStartedAt = minuteClock.now(SystemClock.elapsedRealtime())

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        imageReader?.setOnImageAvailableListener({ reader -> processLatestImage(reader) }, workerHandler)

        virtualDisplay = newProjection.createVirtualDisplay(
            "Q-Lens-Quotex",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            workerHandler
        ) ?: throw IllegalStateException("تعذر إنشاء شاشة الالتقاط الافتراضية")

        captureRecoveryAttempts = 0
        lastCaptureRecoveryAt = 0L
        lastHealthSampleAt = 0L
        recommendedFrameIntervalMs = FRAME_INTERVAL_MS
        signalTimingGate.reset()
        ChartVisionAnalyzer.resetTracking()
        activeIntervalId = signalTimingGate.intervalId(captureStartedAt)
        minuteLatch.reset()
        preCloseStabilityGate.reset()
        clearEntryConfirmation()
        forecastLatch.reset()
        AtlasAutoStrategySelector.reset()
        captureLatencySamples.clear()
        lastCaptureLatencyMs = 0L
        maxCaptureLatencyMs = 0L
        missedOpportunityMinutes = 0
        lastQualificationReason = "تم تعيين محرك مستقل واحد من 105؛ لا يوجد دمج بين الاستراتيجيات."
        quotexClock.reset()
        chartMinuteAlignmentGuard.reset()
        activeStrategyId = AtlasStrategySelectionStore.selectedId(this@ScreenAnalyzerService)
        latchedDecision = AtlasStrategyRouter.waitDecision(
            "اختر إطار M1؛ المحرك النشط: " + AtlasStrategyCatalogue.title(activeStrategyId!!),
            0,
            activeStrategyId!!
        )
        lastFrameAt = 0L
        lastAnalyzedAt = 0L
        frameNumber = 0L
        analyzedFrameNumber = 0L
        lastVisualFingerprint = null
        captureFrameHistory.clear()
        unchangedVisualFrames = 0
        lastMetadataScanAt = 0L
        metadataScanInFlight = false
        pairCandidate = ""
        pairCandidateHits = 0
        timeframeCandidate = ""
        timeframeCandidateHits = 0
        pairConfirmedForSession = false
        MarketScreenMetadataStore.setTimeframe(this, "M1")
        timeframeConfirmedForSession = true
        PaperSignalJournal.invalidateAllPending(this)
        MarketScreenMetadataStore.setStatus(this, "جارٍ تحليل مخطط M1؛ تأكيد الزوج مطلوب لسجل النتائج فقط")
        VisionStateStore.reset(this, "بدأت مشاركة الشاشة؛ بانتظار أول إطار من Quotex")
        VisionStateStore.setStatus(this, true, "بدأت مشاركة الشاشة؛ بانتظار أول إطار من Quotex")
        showOverlay()
        mainHandler.removeCallbacks(watchdog)
        mainHandler.postDelayed(watchdog, 2500L)
    }

    private fun recreateVirtualDisplay(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || projection == null || workerHandler == null) return
        try {
            val density = resources.displayMetrics.densityDpi
            val (captureWidth, captureHeight, captureDensity) =
                scaledCaptureConfig(width, height, density)
            val oldReader = imageReader
            imageReader = ImageReader.newInstance(
                captureWidth, captureHeight, PixelFormat.RGBA_8888, 3
            )
            imageReader?.setOnImageAvailableListener({ reader -> processLatestImage(reader) }, workerHandler)
            virtualDisplay?.resize(captureWidth, captureHeight, captureDensity)
            virtualDisplay?.setSurface(imageReader?.surface)
            oldReader?.close()
            // A resized chart changes candle x-coordinates and pixel geometry.
            // Never reuse track IDs or minute-alignment proof across that boundary.
            ChartVisionAnalyzer.resetTracking()
            chartMinuteAlignmentGuard.reset()
            minuteLatch.reset()
            clearEntryConfirmation()
            forecastLatch.reset()
            latchedDecision = AtlasStrategyRouter.waitDecision(
                "تغيّرت أبعاد شاشة الالتقاط؛ أعيد بناء تتبع الشموع والتحقق من هوية الشمعة الجارية.",
                0,
                AtlasStrategySelectionStore.selectedId(this)
            )
            captureFrameHistory.clear()
            lastVisualFingerprint = null
            unchangedVisualFrames = 0
            AtlasAutoStrategySelector.reset()
            VisionStateStore.setStatus(
                this, true,
                "تغيرت أبعاد الالتقاط إلى " + captureWidth + "×" + captureHeight +
                    "؛ أعيد ضبط تتبع الشموع ومحاذاة الدقيقة قبل استئناف الإشارات."
            )
        } catch (error: Exception) {
            val message = "فشل ضبط أبعاد التقاط الشاشة: " + (error.message ?: "خطأ")
            VisionStateStore.setStatus(this, true, message)
            mainHandler.post { reasonText?.text = message }
        }
    }

    private fun processLatestImage(reader: ImageReader) {
        val image: Image = try {
            reader.acquireLatestImage() ?: return
        } catch (error: Exception) {
            val message = "تعذر استلام إطار الشاشة: " + (error.message ?: "خطأ")
            VisionStateStore.setStatus(this, projection != null, message)
            mainHandler.post { reasonText?.text = message }
            return
        }

        try {
            // Image.timestamp is source-clock dependent. It is not safe to treat
            // it as elapsedRealtime for UTC/Quotex synchronization. Use the
            // receiver's elapsedRealtime sample, mapped by the session anchor.
            val receiveElapsedNanos = SystemClock.elapsedRealtimeNanos()
            val receiveMonotonicNanos = System.nanoTime()
            recordCaptureLatency(image.timestamp, receiveElapsedNanos, receiveMonotonicNanos)
            val elapsedNow = receiveElapsedNanos / 1_000_000L
            val deviceNow = minuteClock.now(elapsedNow)
            val wallNow = System.currentTimeMillis()
            val clockOffsetMillis = minuteClock.wallClockOffsetMillis(wallNow, elapsedNow)
            lastFrameAt = deviceNow
            captureRecoveryAttempts = 0
            lastCaptureRecoveryAt = 0L
            if (deviceNow - lastHealthSampleAt >= 5_000L) {
                val health = DeviceHealthMonitor.sample(applicationContext)
                lastDeviceHealthText = health.displayText
                recommendedFrameIntervalMs = health.recommendedFrameIntervalMs
                lastHealthSampleAt = deviceNow
            }
            frameNumber += 1
            if (deviceNow - lastAnalyzedAt < recommendedFrameIntervalMs) return
            lastAnalyzedAt = deviceNow
            analyzedFrameNumber += 1

            val bitmap = imageToBitmap(image)
                ?: throw IllegalStateException("وصل إطار فارغ أو غير صالح من Android")
            try {
                val frameExclusion = overlayExclusionRegion
                val fingerprint = visualFingerprint(bitmap, frameExclusion)
                val detailedFrameChanged = captureFrameHistory.observe(bitmap, frameExclusion)
                if (lastVisualFingerprint == fingerprint && !detailedFrameChanged) unchangedVisualFrames++
                else unchangedVisualFrames = 0
                lastVisualFingerprint = fingerprint
                // The OCR text comes from this captured frame. Tag it with the
                // session's stable receive-time epoch, not Image.timestamp's
                // potentially different timebase.
                maybeDetectScreenMetadata(bitmap, deviceNow)
                val syncedQuotexNow = quotexClock.now(deviceNow)
                val now = syncedQuotexNow ?: deviceNow
                val quotexClockReady = quotexClock.isSynchronized(deviceNow)
                val intervalId = signalTimingGate.intervalId(now)
                val trackingTimeframe = MarketScreenMetadataStore.timeframe(this@ScreenAnalyzerService)
                val detectedVision = ChartVisionAnalyzer.analyze(
                    bitmap,
                    minuteIntervalId = intervalId.takeIf {
                        quotexClockReady && syncedQuotexNow != null && trackingTimeframe == "M1"
                    },
                    excludedRegion = frameExclusion
                )
                // A quiet chart may legitimately render identical candle pixels.
                // Treat it as frozen only after the visible UTC clock also stops
                // providing a fresh, consistent synchronization sample.
                val effectiveFreezeFrames = VisualFreezeGuard.diagnosticFrameCount(
                    unchangedVisualFrames, quotexClockReady
                )
                val visionResult = if (VisualFreezeGuard.isFrozen(
                        unchangedVisualFrames, quotexClockReady
                    )
                ) {
                    val frozen = AtlasStrategyRouter.waitDecision(
                        "لم تتغير صورة الرسم ولم تعد ساعة UTC الظاهرة تتقدم بصورة متزامنة؛ أُوقف التحليل لاحتمال تجمّد الالتقاط.",
                        detectedVision.closedCandles.size,
                        AtlasStrategySelectionStore.selectedId(this@ScreenAnalyzerService)
                    )
                    detectedVision.copy(
                        decision = frozen,
                        preCloseDecision = frozen,
                        diagnostics = detectedVision.diagnostics.copy(visualFreezeFrames = effectiveFreezeFrames)
                    )
                } else {
                    detectedVision.copy(
                        diagnostics = detectedVision.diagnostics.copy(visualFreezeFrames = effectiveFreezeFrames)
                    )
                }
                if (!quotexClockReady && (
                    latchedDecision?.signal == "UP" || latchedDecision?.signal == "DOWN" ||
                        pendingEntryDecision != null || confirmedEntryIntervalId != Long.MIN_VALUE
                    )
                ) {
                    // A previously locked call/put must not survive expiry of the
                    // visible Quotex clock sync and reappear as a late entry.
                    minuteLatch.reset()
                    preCloseStabilityGate.reset()
                    clearEntryConfirmation()
                    forecastLatch.reset()
                    AtlasAutoStrategySelector.reset()
                    latchedDecision = AtlasStrategyRouter.waitDecision(
                        "انتهت صلاحية مزامنة ساعة Quotex؛ أُلغيت الإشارة السابقة حتى تعود قراءتا UTC متوافقتين.",
                        visionResult.closedCandles.size,
                        AtlasStrategySelectionStore.selectedId(this@ScreenAnalyzerService)
                    )
                }
                val activePair = PaperSignalJournal.activePair(this@ScreenAnalyzerService)
                val activeTimeframe = MarketScreenMetadataStore.timeframe(this@ScreenAnalyzerService)
                val selectedEngine = AtlasStrategySelectionStore.selectedId(this@ScreenAnalyzerService)
                if (activeStrategyId != selectedEngine) {
                    minuteLatch.reset()
                    preCloseStabilityGate.reset()
                    clearEntryConfirmation()
                    AtlasAutoStrategySelector.reset()
                    latchedDecision = AtlasStrategyRouter.waitDecision(
                        "تم تفعيل محرك ${AtlasStrategyCatalogue.title(selectedEngine)} وحده؛ أُلغيت أي إشارة سابقة للمحرك السابق.",
                        visionResult.closedCandles.size,
                        selectedEngine
                    )
                    lastQualificationReason = "المحرك المحدد الآن: " + AtlasStrategyCatalogue.title(selectedEngine)
                    activeStrategyId = selectedEngine
                }
                val chartMinuteAligned = quotexClockReady && syncedQuotexNow != null &&
                    activeTimeframe == "M1" &&
                    chartMinuteAlignmentGuard.observe(
                        intervalId = intervalId,
                        latestClosedTrackId = visionResult.closedCandles.lastOrNull()?.trackId ?: 0L,
                        currentFormingTrackId = visionResult.allCandles.lastOrNull()?.trackId ?: 0L,
                        rolloverVerifiedByTracker = visionResult.verifiedMinuteRollover
                    )
                if (chartMinuteAligned && pairConfirmedForSession && timeframeConfirmedForSession &&
                    activeTimeframe == "M1"
                ) {
                    EveryCandleForecastJournal.resolvePrevious(
                        applicationContext,
                        activePair,
                        intervalId,
                        visionResult.closedCandles.lastOrNull()
                    )
                }
                val baseDecision = visionResult.preCloseDecision ?: visionResult.decision
                val selectedDecision = when {
                    activeTimeframe != "M1" -> AtlasStrategyRouter.waitDecision(
                        "[WAIT:STRATEGY_NOT_APPLICABLE] اختر إطار M1؛ المحركات المستقلة مصممة لشموع الدقيقة.",
                        visionResult.closedCandles.size,
                        selectedEngine
                    )
                    !quotexClockReady || syncedQuotexNow == null -> AtlasStrategyRouter.waitDecision(
                        "[WAIT:SYNCHRONIZATION_ERROR] بانتظار قراءتين ثابتتين لساعة Quotex قبل محاذاة الدقيقة.",
                        visionResult.closedCandles.size,
                        selectedEngine
                    )
                    visionResult.diagnostics.visualFreezeFrames >= 7 -> AtlasStrategyRouter.waitDecision(
                        "[WAIT:STALE_SCREEN_DATA] الرسم متوقف؛ تم تعطيل تحليل الدخول حتى عودة الإطارات.",
                        visionResult.closedCandles.size,
                        selectedEngine
                    )
                    else -> AtlasStrategyRouter.evaluate(
                        selectedId = selectedEngine,
                        closedCandles = visionResult.closedCandles,
                        formingCandle = visionResult.allCandles.lastOrNull(),
                        diagnosticBase = baseDecision.copy(
                            closedCandles = visionResult.closedCandles.size
                        ),
                        context = this@ScreenAnalyzerService,
                        minuteIntervalId = intervalId
                    )
                }
                val rawAnalysis = visionResult.copy(
                    decision = selectedDecision,
                    preCloseDecision = selectedDecision
                )
                val diagnostics = rawAnalysis.diagnostics.copy(
                    frameNumber = frameNumber,
                    lastFrameAt = wallNow,
                    analyzedFrameNumber = analyzedFrameNumber
                )
                if (intervalId != activeIntervalId) {
                    activeIntervalId = intervalId
                    preCloseStabilityGate.reset()
                    val preparedForThisMinute = minuteLatch.decisionFor(intervalId)
                    if (preparedForThisMinute != null) {
                        missedOpportunityMinutes = 0
                        pendingEntryDecision = preparedForThisMinute
                        pendingEntryTargetIntervalId = intervalId
                        confirmedEntryIntervalId = Long.MIN_VALUE
                        entryConfirmationGate.reset()
                        lastQualificationReason =
                            "التوقع المبدئي اجتاز فحوص ما قبل الافتتاح؛ بانتظار إعادة تأكيد الشمعة الجديدة قبل السماح بالدخول."
                        latchedDecision = AtlasStrategyRouter.waitDecision(
                            "توقع مبدئي " +
                                (if (preparedForThisMinute.signal == "UP") "CALL" else "PUT") +
                                "؛ لا تدخل بعد. نتحقق من اتجاه شمعة الدقيقة الجديدة عبر إطارات شاشة مستقلة.",
                            preparedForThisMinute.closedCandles,
                            selectedEngine
                        )
                    } else {
                        clearEntryConfirmation()
                        missedOpportunityMinutes += 1
                        latchedDecision = AtlasStrategyRouter.waitDecision(
                            "لم يكتمل إعداد الاستراتيجية المحددة في النافذة السابقة؛ تم تجاوز هذه الدقيقة ويستمر الفحص دون فرض إشارة.",
                            0,
                            selectedEngine
                        )
                    }
                }

                val inSignalWindow = signalTimingGate.isInPublishWindow(now)
                val liveCandidate = if (inSignalWindow) {
                    rawAnalysis.preCloseDecision ?: rawAnalysis.decision
                } else rawAnalysis.decision
                val hasDirection = liveCandidate.signal == "UP" || liveCandidate.signal == "DOWN"
                val nextIntervalId = intervalId + 1L
                val historyReady = activeTimeframe == "M1" &&
                    visionResult.closedCandles.size >= AtlasStrategyRouter.REQUIRED_CANDLES
                val frameQuality = SignalFrameQualityGate.evaluate(
                    diagnostics = diagnostics,
                    closedCandleCount = visionResult.closedCandles.size,
                    requiredClosedCandles = AtlasStrategyRouter.REQUIRED_CANDLES
                )
                val visualReady = frameQuality.accepted
                val frameReady =
                    quotexClockReady &&
                        pairConfirmedForSession &&
                        timeframeConfirmedForSession &&
                        chartMinuteAligned &&
                        historyReady &&
                        visualReady
                // The selected engine remains independent. These are final data/market-risk
                // gates only; they can reject a candidate but never vote or reverse its direction.
                val formingForGuards = visionResult.allCandles.lastOrNull()
                val hasDirectionalCandidate = liveCandidate.signal == "UP" || liveCandidate.signal == "DOWN"
                // Re-evaluate the exact same risk envelope at the actual entry boundary.
                // A setup that becomes noisy, invalid, or uneconomic after candle open
                // must be cancelled rather than confirmed from direction/score alone.
                val noiseAssessment = if (hasDirectionalCandidate && historyReady) {
                    MarketNoiseFilter.evaluate(
                        visionResult.closedCandles, formingForGuards, liveCandidate.marketRegime
                    )
                } else null
                val falseSignalAssessment = if (hasDirectionalCandidate && historyReady) {
                    FalseSignalDetector.evaluate(
                        visionResult.closedCandles, formingForGuards, liveCandidate.signal
                    )
                } else null
                val payoutAssessment = if (hasDirectionalCandidate && pairConfirmedForSession) {
                    PayoutAwareSignalGate.evaluate(
                        applicationContext, activePair, liveCandidate.strategyName,
                        liveCandidate.marketRegime
                    )
                } else null
                // The professional filter is a final risk/location check for the one
                // selected engine. It does not combine votes or change its direction.
                val professionalAssessment = if (hasDirectionalCandidate && historyReady) {
                    ProfessionalTradeFilter.evaluate(
                        history = visionResult.closedCandles,
                        trigger = formingForGuards,
                        candidate = liveCandidate
                    )
                } else null
                val candidateQualified = StrategySignalAdmission.canConfirmEntry(
                    frameReady = frameReady,
                    decision = liveCandidate,
                    noiseBlocked = noiseAssessment?.blocked == true,
                    falseSignalBlocked = falseSignalAssessment?.blocked == true,
                    payoutAllowed = payoutAssessment?.allowed != false
                ) && professionalAssessment?.accepted != false
                var entryConfirmedNow = false
                val pendingDecision = pendingEntryDecision
                if (pendingDecision != null && pendingEntryTargetIntervalId == intervalId) {
                    val sameEngineStillQualified = candidateQualified &&
                        liveCandidate.signal == pendingDecision.signal &&
                        liveCandidate.strategyName == pendingDecision.strategyName
                    val entryAssessment = entryConfirmationGate.observe(
                        scopeKey = activePair + "|" + activeTimeframe + "|" + selectedEngine + "|" + pendingDecision.strategyName,
                        targetIntervalId = intervalId,
                        direction = pendingDecision.signal,
                        frameSequence = analyzedFrameNumber,
                        observedAtMillis = now,
                        formingCandle = formingForGuards.takeIf { sameEngineStillQualified }
                    )
                    lastQualificationReason = if (sameEngineStillQualified) {
                        entryAssessment.reason
                    } else {
                        "لم تعد شروط الاستراتيجية وجودة البيانات ومخاطر السوق والعائد كلها مستوفاة عند افتتاح شمعة الهدف؛ لا يُسمح بالدخول. " +
                            entryAssessment.reason +
                            (professionalAssessment?.takeIf { !it.accepted }?.let { " | فحص المحترفين: " + it.reason } ?: "")
                    }
                    when (entryAssessment.status) {
                        EntryConfirmationStatus.CONFIRMED -> {
                            latchedDecision = pendingDecision.copy(
                                reason = pendingDecision.reason + " " + entryAssessment.reason,
                                directionBias = pendingDecision.directionBias + " — تم تأكيد الدخول بعد افتتاح الشمعة"
                            )
                            confirmedEntryIntervalId = intervalId
                            pendingEntryDecision = null
                            pendingEntryTargetIntervalId = Long.MIN_VALUE
                            entryConfirmedNow = true
                        }
                        EntryConfirmationStatus.CANCELLED -> {
                            pendingEntryDecision = null
                            pendingEntryTargetIntervalId = Long.MIN_VALUE
                            confirmedEntryIntervalId = Long.MIN_VALUE
                            latchedDecision = AtlasStrategyRouter.waitDecision(
                                entryAssessment.reason,
                                visionResult.closedCandles.size,
                                selectedEngine
                            )
                        }
                        EntryConfirmationStatus.WAITING -> {
                            latchedDecision = AtlasStrategyRouter.waitDecision(
                                entryAssessment.reason,
                                visionResult.closedCandles.size,
                                selectedEngine
                            )
                        }
                    }
                }
                val patternReport = if (historyReady && formingForGuards != null) {
                    SmartCandlePatternRecognizer.recognize(visionResult.closedCandles, formingForGuards)
                } else null
                val selectedOption = AtlasStrategyCatalogue.byName(liveCandidate.strategyName)
                val expiryRecommendation = if (hasDirectionalCandidate && historyReady && selectedOption != null) {
                    SignalExpiryOptimizer.optimize(selectedOption.id, visionResult.closedCandles)
                } else null
                val preflightDiagnostic = listOfNotNull(
                    noiseAssessment?.reason,
                    falseSignalAssessment?.reason,
                    payoutAssessment?.reason,
                    professionalAssessment?.reason,
                    expiryRecommendation?.reason
                ).joinToString(" ")

                val stablePreCloseCandidate = if (
                    inSignalWindow && candidateQualified && hasDirection && frameReady &&
                    pairConfirmedForSession && timeframeConfirmedForSession && activeTimeframe == "M1"
                ) {
                    preCloseStabilityGate.observe(
                        scopeKey = "$activePair|$activeTimeframe|$selectedEngine|${liveCandidate.strategyName}",
                        directionNow = liveCandidate.signal,
                        targetInterval = nextIntervalId,
                        frameSequence = analyzedFrameNumber,
                        observedAtMillis = now
                    )
                } else {
                    if (inSignalWindow) preCloseStabilityGate.reject(nextIntervalId)
                    false
                }
                // Forecast is independent from entry admission. It is refreshed from each
                // valid frame, then one direction is frozen for the target M1 candle.
                val forecastCandidate = if (
                    historyReady && quotexClockReady && activeTimeframe == "M1" &&
                    visionResult.diagnostics.visualFreezeFrames < 7
                ) {
                    EveryCandleForecastEngine.predict(
                        visionResult.closedCandles,
                        visionResult.allCandles.lastOrNull()
                    )
                } else null
                if (signalTimingGate.isFinalizationTime(now) && frameReady &&
                    pairConfirmedForSession && timeframeConfirmedForSession &&
                    activeTimeframe == "M1" && forecastCandidate != null &&
                    forecastLatch.lock(activePair, nextIntervalId, forecastCandidate)
                ) {
                    EveryCandleForecastJournal.recordPending(
                        applicationContext, activePair, nextIntervalId, forecastCandidate
                    )
                }

                if (inSignalWindow && !minuteLatch.isLockedFor(nextIntervalId)) {
                    lastQualificationReason = when {
                        activeTimeframe != "M1" ->
                            "اختر إطار M1؛ مرشح الدخول المشترك يعمل على شموع الدقيقة."
                        !quotexClockReady ->
                            "بانتظار قراءتين ثابتتين لساعة الشاشة."
                        !chartMinuteAligned ->
                            "هوية الشمعة المغلقة والشمعة الجارية لم تثبتا بصرياً بعد."
                        !historyReady ->
                            "يلزم ظهور " + AtlasStrategyRouter.REQUIRED_CANDLES +
                                " شمعة M1 مغلقة وقراءة شمعة جارية."
                        !visualReady ->
                            frameQuality.reason
                        !hasDirection ->
                            "لم ينتج المحرك المستقل المختار اتجاه UP/DOWN بعد."
                        noiseAssessment?.blocked == true -> noiseAssessment.reason
                        falseSignalAssessment?.blocked == true -> falseSignalAssessment.reason
                        payoutAssessment?.allowed == false -> payoutAssessment.reason
                        professionalAssessment?.accepted == false -> professionalAssessment.reason
                        !stablePreCloseCandidate ->
                            "بانتظار تأكيد الاتجاه نفسه عبر إطارين مستقلين وحديثين للشمعة المستهدفة؛ لا تُنشر إشارة من إطار منفرد."
                        else ->
                            "اجتاز المحرك المختار شروطه الفنية وفحوص الصورة والسوق والعائد. " +
                                preflightDiagnostic.take(360)
                    }

                    if (signalTimingGate.isFinalizationTime(now)) {
                        val finalCandidate = liveCandidate.takeIf { candidateQualified && stablePreCloseCandidate }
                        if (finalCandidate != null) {
                            val locked = finalCandidate.copy(
                                reason = finalCandidate.reason +
                                    " ثُبتت الإشارة في نافذة 6.0–4.5 ثانية قبل بداية الدقيقة بعد تأكيد الاتجاه على إطارين مستقلين واجتياز فحوص البيانات والمخاطر. " +
                                    preflightDiagnostic.take(420)
                            )
                            if (minuteLatch.lock(nextIntervalId, locked)) {
                                latchedDecision = locked
                                // PREPARE only. The same strategy, direction and 70-point
                                // floor must still hold after target open before ENTRY appears.
                                lastQualificationReason =
                                    "توقع مبدئي " +
                                        (if (locked.signal == "UP") "CALL" else "PUT") +
                                        "؛ يمنع الدخول حتى يعيد المحرك نفسه تأكيد الاتجاه بعد افتتاح شمعة الهدف."
                                missedOpportunityMinutes = 0
                                SignalReplayJournal.recordPending(
                                    applicationContext, activePair, nextIntervalId, locked,
                                    visionResult.closedCandles, formingForGuards
                                )
                            }
                        } else {
                            lastQualificationReason += "؛ لم تُنشر إشارة لأن شروط التأكيد لم تكتمل في نافذة الإغلاق."
                        }
                    }
                }

                val stableDecision = latchedDecision ?: AtlasStrategyRouter.waitDecision(
                    "بانتظار محاذاة الشموع واجتياز فحص جودة بيانات الشاشة للمحرك المختار.",
                    0,
                    selectedEngine
                )
                val hasLockedSignal =
                    confirmedEntryIntervalId == intervalId &&
                        (stableDecision.signal == "UP" || stableDecision.signal == "DOWN")
                val hasLiveCandidate =
                    rawAnalysis.decision.signal == "UP" || rawAnalysis.decision.signal == "DOWN"
                // Show only a candidate that has already passed all pre-close gates.
                // PREPARE is informational and is never rendered as an executable ENTRY.
                val preparedForDisplay = when {
                    pendingEntryDecision != null && pendingEntryTargetIntervalId == intervalId ->
                        pendingEntryDecision
                    minuteLatch.isLockedFor(nextIntervalId) ->
                        minuteLatch.decisionFor(nextIntervalId)
                    else -> null
                }?.takeIf { it.signal == "UP" || it.signal == "DOWN" }?.let { prepared ->
                    prepared.copy(
                        signal = if (prepared.signal == "UP") "PREPARE_UP" else "PREPARE_DOWN",
                        directionBias = prepared.directionBias + " — توقع مبدئي، ليس دخولاً مؤكداً",
                        reason = prepared.reason +
                            " | PREPARE فقط: لا تدخل حتى تظهر ENTRY بعد تأكيد شمعة الهدف."
                    )
                }
                val displayDecision = when {
                    !quotexClockReady -> AtlasStrategyRouter.waitDecision(
                        "ساعة الشاشة غير متزامنة؛ لا أعرض إشارة دخول قبل قراءتين حديثتين ومتوافقتين.",
                        rawAnalysis.closedCandles.size,
                        selectedEngine
                    ).copy(
                        marketRegime = rawAnalysis.decision.marketRegime,
                        strategyConsensus = rawAnalysis.decision.strategyConsensus
                    )
                    !chartMinuteAligned -> {
                        val candidate = rawAnalysis.decision
                        val hasUnalignedCandidate = candidate.signal == "UP" || candidate.signal == "DOWN"
                        val diagnostic = if (hasUnalignedCandidate) {
                            "المحرك أنتج مرشح " + candidate.signal + " بدرجة " +
                                candidate.strengthScore + "/100، لكنه غير قابل للنشر حتى تتأكد محاذاة شمعة M1."
                        } else {
                            "لم ينتج المحرك مرشح UP/DOWN بعد. تشخيصه: " + candidate.reason
                        }
                        AtlasStrategyRouter.waitDecision(
                            "هوية آخر شمعة مغلقة والشمعة الجارية غير ثابتة بعد؛ لا تُنشر إشارة قبل قراءتين بصريتين متوافقتين.",
                            rawAnalysis.closedCandles.size,
                            selectedEngine
                        ).copy(
                            reason = diagnostic,
                            marketRegime = candidate.marketRegime,
                            overallTrend = candidate.overallTrend,
                            instantTrend = candidate.instantTrend,
                            strategyName = candidate.strategyName,
                            directionBias = if (hasUnalignedCandidate) {
                                "مرشح " + candidate.signal + " غير مقفل — انتظار محاذاة M1"
                            } else candidate.directionBias,
                            strengthScore = candidate.strengthScore,
                            strategyConsensus = candidate.strategyConsensus
                        )
                    }
                    hasLockedSignal -> stableDecision
                    preparedForDisplay != null -> preparedForDisplay
                    hasLiveCandidate -> rawAnalysis.decision.copy(
                        signal = "SCAN",
                        directionBias = rawAnalysis.decision.directionBias + " — مرشح غير مقفل",
                        reason = rawAnalysis.decision.reason +
                            " | مرشح مبدئي فقط؛ لا تدخل قبل ظهور ENTRY CALL أو ENTRY PUT بعد تأكيد شمعة الهدف."
                    )
                    else -> rawAnalysis.decision
                }
                val lockedCurrentForecast = forecastLatch.current(activePair, intervalId)
                val lockedNextForecast = forecastLatch.current(activePair, nextIntervalId)
                val selectedForecast = if (inSignalWindow) {
                    lockedNextForecast ?: lockedCurrentForecast ?: forecastCandidate
                } else {
                    lockedCurrentForecast ?: lockedNextForecast ?: forecastCandidate
                }
                val forecastTargetIntervalId = when {
                    inSignalWindow && lockedNextForecast != null -> nextIntervalId
                    lockedCurrentForecast != null -> intervalId
                    lockedNextForecast != null -> nextIntervalId
                    else -> nextIntervalId
                }
                val forecastIsLocked =
                    forecastLatch.current(activePair, forecastTargetIntervalId) != null
                val forecastPerformance = EveryCandleForecastJournal.stats(
                    applicationContext, activePair
                ).displayText()
                val replaySummary = SignalReplayJournal.summary(applicationContext, activePair)
                val replayRecent = SignalReplayJournal.recentReplayText(applicationContext, activePair, 3)
                val guardDisplay = buildString {
                    patternReport?.let { append("أنماط الشموع: ").append(it.summary()).append("؛ ") }
                    expiryRecommendation?.let {
                        append("انتهاء مقترح: ").append(it.minutes).append(" دقيقة؛ ")
                            .append(it.reason).append("؛ ")
                    }
                    payoutAssessment?.let { append(it.reason).append("؛ ") }
                    noiseAssessment?.takeIf { it.blocked }?.let { append(it.reason).append("؛ ") }
                    falseSignalAssessment?.takeIf { it.blocked }?.let { append(it.reason).append("؛ ") }
                    append("سجل إعادة العرض: ").append(replaySummary.display()).append("؛ ")
                    append("آخر السجلات: ").append(replayRecent)
                }
                val decisionWithForecast = displayDecision.copy(
                    reason = displayDecision.reason + if (guardDisplay.isBlank()) "" else "\\n" + guardDisplay.take(560),
                    forecastDirection = selectedForecast?.direction ?: "",
                    forecastStrength = selectedForecast?.strength ?: 0,
                    forecastGrade = selectedForecast?.grade ?: "بيانات غير كافية",
                    forecastReason = selectedForecast?.explanation
                        ?: "يلزم 40 شمعة M1 مغلقة وقراءة شمعة جارية صالحة.",
                    forecastTargetIntervalId = forecastTargetIntervalId,
                    forecastLocked = forecastIsLocked,
                    forecastPerformance = forecastPerformance
                )
                val analysis = rawAnalysis.copy(
                    diagnostics = diagnostics,
                    decision = decisionWithForecast
                )

                // Resolve or create paper outcomes only when the visible M1 history
                // is complete, evenly spaced, fresh and image-quality checked.
                val journalInputValid = quotexClockReady && syncedQuotexNow != null &&
                    chartMinuteAligned &&
                    pairConfirmedForSession && timeframeConfirmedForSession &&
                    activeTimeframe == "M1" &&
                    // Use the very same frame-quality decision that guards entry.
                    // Lower journal-only thresholds can contaminate learning with
                    // outcomes derived from an unreliable screenshot.
                    frameQuality.accepted &&
                    (rawAnalysis.allCandles.lastOrNull()?.trackId ?: 0L) > 0L &&
                    BollingerMaEngine.mapClosedBarsToQuotexMinutes(
                        rawAnalysis.closedCandles, syncedQuotexNow
                    ) != null

                // Record a new paper signal only once after live entry confirmation,
                // never when the earlier pre-close preparation candidate is locked.
                if (journalInputValid) {
                    SignalReplayJournal.bindTargetTrack(
                        applicationContext, activePair, intervalId,
                        rawAnalysis.allCandles.lastOrNull()?.trackId ?: 0L
                    )
                    SignalReplayJournal.resolveMatured(
                        applicationContext, activePair, intervalId,
                        rawAnalysis.closedCandles.lastOrNull()
                    )
                    PaperSignalJournal.onAnalysis(
                        applicationContext,
                        stableDecision,
                        rawAnalysis.closedCloses,
                        now,
                        recordNewSignal = entryConfirmedNow &&
                            (stableDecision.signal == "UP" || stableDecision.signal == "DOWN"),
                        targetIntervalId = intervalId,
                        entryValue = formingForGuards?.close ?: rawAnalysis.allCandles.lastOrNull()?.close,
                        expiresAt = now + 60_000L,
                        displayNow = wallNow,
                        closedCandles = rawAnalysis.closedCandles,
                        targetTrackId = rawAnalysis.allCandles.lastOrNull()?.trackId ?: 0L,
                        observedIntervalId = intervalId
                    )
                }

                val signalTargetInterval = when {
                    confirmedEntryIntervalId == intervalId &&
                        (stableDecision.signal == "UP" || stableDecision.signal == "DOWN") -> intervalId
                    pendingEntryTargetIntervalId == intervalId && pendingEntryDecision != null -> intervalId
                    minuteLatch.isLockedFor(intervalId) -> intervalId
                    minuteLatch.isLockedFor(intervalId + 1L) -> intervalId + 1L
                    else -> intervalId + 1L
                }
                val targetEntryAt = signalTargetInterval * 60_000L
                val entryClockText = formatUtc(
                    if (confirmedEntryIntervalId == intervalId) now else targetEntryAt
                )
                val expiryClockText = formatUtc(
                    if (confirmedEntryIntervalId == intervalId) now + 60_000L else targetEntryAt + 60_000L
                )
                val status = when {
                    diagnostics.visualFreezeFrames >= 7 ->
                        "الرسم متجمّد؛ حرّك الرسم أو أعد تشغيل الالتقاط."
                    activeTimeframe != "M1" ->
                        "اختر إطار M1 في Quotex؛ موجّه الاستراتيجيات يحتاج 40 شمعة M1 مغلقة على الأقل مع شمعة جارية."
                    !quotexClockReady ->
                        "بانتظار قراءتين متتاليتين متوافقتين لساعة الشاشة."
                    !chartMinuteAligned ->
                        "بانتظار ثبات هوية آخر شمعة مغلقة والشمعة الجارية في قراءتين بصريتين متتاليتين."
                    visionResult.closedCandles.size < AtlasStrategyRouter.REQUIRED_CANDLES ->
                        "شموع M1 المغلقة: " + visionResult.closedCandles.size + "/" + AtlasStrategyRouter.REQUIRED_CANDLES +
                            "؛ وسّع الرسم لإظهار " + AtlasStrategyRouter.REQUIRED_CANDLES + " شمعة على الأقل."
                    entryConfirmedNow ->
                        "تم تأكيد دخول " + (if (stableDecision.signal == "UP") "CALL" else "PUT") +
                            " بعد افتتاح شمعة الهدف عبر إطارات مستقلة؛ وقت التأكيد " +
                            entryClockText + " UTC، والانتهاء النظري " + expiryClockText + "."
                    pendingEntryDecision != null && pendingEntryTargetIntervalId == intervalId ->
                        "التوقع المبدئي اجتاز الفحص السابق؛ إعادة التحقق من الشمعة الجديدة جارية. لا تدخل قبل ظهور ENTRY CALL أو ENTRY PUT."
                    inSignalWindow ->
                        "يجري تقييم المحرك المختار؛ نافذة تثبيت الإشارة 6.0–4.5 ثانية مع تأكيد إطارين قبل الدقيقة التالية بعد فحص جودة البيانات."
                    hasLiveCandidate && !hasLockedSignal ->
                        "المحرك أصدر مرشحاً فنياً؛ بانتظار نافذة تثبيت الدخول واجتياز فحص جودة البيانات."
                    signalTimingGate.isDeadlineMissed(now) &&
                        !minuteLatch.isLockedFor(intervalId + 1L) ->
                        "لم يكتمل إعداد الاستراتيجية المختارة؛ يستمر الفحص للدقيقة التالية."
                    hasLockedSignal ->
                        "دخول مؤكد " + (if (stableDecision.signal == "UP") "CALL" else "PUT") +
                            "؛ وقت التأكيد " + entryClockText + " UTC."
                    else ->
                        "تحليل الاستراتيجية المختارة فقط؛ لا تدخل قبل ظهور إشارة مقفلة."
                }
                VisionStateStore.write(
                    this@ScreenAnalyzerService,
                    true,
                    status,
                    analysis.detectedCandles,
                    decisionWithForecast,
                    diagnostics,
                    null,
                    null,
                    if (quotexClockReady) {
                        "ساعة الشاشة مقروءة بصرياً؛ فرق التقدير عن Android: " +
                            (quotexClock.offsetMillis(deviceNow) ?: 0L) + " ms."
                    } else {
                        "ساعة الشاشة غير مقروءة أو غير متزامنة؛ تم تعليق إشارات الدخول."
                    },
                    CaptureLatencyStats(
                        lastMs = lastCaptureLatencyMs,
                        averageMs = if (captureLatencySamples.isEmpty()) 0L else captureLatencySamples.average().toLong(),
                        maxMs = maxCaptureLatencyMs,
                        samples = captureLatencySamples.size
                    ),
                    clockOffsetMillis,
                    qualificationReason = lastQualificationReason
                )
                val targetIntervalForOverlay = when {
                    confirmedEntryIntervalId == intervalId &&
                        (stableDecision.signal == "UP" || stableDecision.signal == "DOWN") -> intervalId
                    pendingEntryTargetIntervalId == intervalId && pendingEntryDecision != null -> intervalId
                    (stableDecision.signal == "UP" || stableDecision.signal == "DOWN") &&
                        minuteLatch.isLockedFor(intervalId) -> intervalId
                    (stableDecision.signal == "UP" || stableDecision.signal == "DOWN") &&
                        minuteLatch.isLockedFor(intervalId + 1L) -> intervalId + 1L
                    else -> intervalId + 1L
                }
                val overlayTargetEntryAt = if (
                    confirmedEntryIntervalId == intervalId &&
                    (stableDecision.signal == "UP" || stableDecision.signal == "DOWN")
                ) now else targetIntervalForOverlay * 60_000L
                val untilBoundary = signalTimingGate.remainingMillis(now)
                mainHandler.post {
                    updateOverlay(analysis, untilBoundary, activePair, overlayTargetEntryAt, now, quotexClockReady)
                }
            } finally {
                bitmap.recycle()
            }
        } catch (error: Exception) {
            val message = "خطأ أثناء تحليل الإطار: " + (error.message ?: error.javaClass.simpleName)
            VisionStateStore.setStatus(this, projection != null, message)
            mainHandler.post { reasonText?.text = message }
        } finally {
            image.close()
        }
    }


    /**
     * Image timestamps are monotonic but source-clock dependent. Compare against
     * both Android monotonic domains and accept only a small, plausible age.
     * This metric is diagnostic only; it is never used to synchronize Quotex.
     */
    private fun recordCaptureLatency(
        frameTimestampNanos: Long,
        receivedElapsedNanos: Long,
        receivedMonotonicNanos: Long
    ) {
        if (frameTimestampNanos <= 0L) return
        val plausibleAges = listOf(
            receivedElapsedNanos - frameTimestampNanos,
            receivedMonotonicNanos - frameTimestampNanos
        ).filter { it in 0L..5_000_000_000L }
        val ageNanos = plausibleAges.minOrNull() ?: return
        val latency = ageNanos / 1_000_000L
        lastCaptureLatencyMs = latency
        maxCaptureLatencyMs = maxOf(maxCaptureLatencyMs, latency)
        captureLatencySamples.add(latency)
        if (captureLatencySamples.size > 60) captureLatencySamples.removeAt(0)
    }

    private fun maybeDetectScreenMetadata(bitmap: Bitmap, now: Long) {
        if (metadataScanInFlight || now - lastMetadataScanAt < 3_000L) return
        lastMetadataScanAt = now
        metadataScanInFlight = true
        var inputBitmap: Bitmap? = null
        try {
        val maxDimension = 1_280
        val scale = minOf(1.0, maxDimension.toDouble() / maxOf(bitmap.width, bitmap.height))
        val targetWidth = maxOf(320, (bitmap.width * scale).toInt())
        val targetHeight = maxOf(320, (bitmap.height * scale).toInt())
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        inputBitmap = if (scaled === bitmap) bitmap.copy(Bitmap.Config.ARGB_8888, false) else scaled
        val bitmapForRecognition = inputBitmap
            ?: throw IllegalStateException("تعذر تجهيز صورة OCR")
        val recognizer = metadataRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .also { metadataRecognizer = it }
        val executor = ContextCompat.getMainExecutor(this)
        recognizer.process(InputImage.fromBitmap(bitmapForRecognition, 0))
            .addOnSuccessListener(executor) { recognized ->
                    if (projection == null || shuttingDown) return@addOnSuccessListener
                    val clockSynced = quotexClock.observe(recognized.text, now)
                    if (clockSynced) {
                        MarketScreenMetadataStore.setStatus(
                            this@ScreenAnalyzerService,
                            "تمت مزامنة توقيت UTC من الساعة الظاهرة في Quotex."
                        )
                    }
                    val overlayMetadataDetected =
                        MarketScreenMetadataDetector.containsOwnOverlayMetadata(recognized.text)
                    val parsed = MarketScreenMetadataDetector.parse(recognized.text)
                    val storedPair = PaperSignalJournal.activePair(this@ScreenAnalyzerService)
                    val storedTimeframe = MarketScreenMetadataStore.timeframe(this@ScreenAnalyzerService)
                    val pairWasConfirmed = pairConfirmedForSession
                    val timeframeWasConfirmed = timeframeConfirmedForSession
                    val trustedMetadata = MarketScreenMetadataDetector.confirmationAfterParse(
                        parsed, pairWasConfirmed, timeframeWasConfirmed
                    )
                    pairConfirmedForSession = trustedMetadata.first
                    timeframeConfirmedForSession = trustedMetadata.second

                    val pairToApply: String?
                    if (parsed.uniquePair != null) {
                        val detected = parsed.uniquePair
                        if (pairCandidate == detected) pairCandidateHits++ else {
                            pairCandidate = detected
                            pairCandidateHits = 1
                        }
                        pairToApply = if (pairCandidateHits >= 2 && detected != storedPair) {
                            pairConfirmedForSession = false
                            detected
                        } else {
                            pairConfirmedForSession = pairCandidateHits >= 2 && detected == storedPair
                            null
                        }
                    } else {
                        pairCandidate = ""
                        pairCandidateHits = 0
                        // Keep the last confirmed pair; OCR can miss one frame.
                        pairToApply = null
                    }

                    val timeframeToApply: String?
                    if (parsed.uniqueTimeframe != null) {
                        val detected = parsed.uniqueTimeframe
                        if (timeframeCandidate == detected) timeframeCandidateHits++ else {
                            timeframeCandidate = detected
                            timeframeCandidateHits = 1
                        }
                        timeframeToApply = if (timeframeCandidateHits >= 2 && detected != storedTimeframe) {
                            timeframeConfirmedForSession = false
                            detected
                        } else {
                            timeframeConfirmedForSession = timeframeCandidateHits >= 2 && detected == storedTimeframe
                            null
                        }
                    } else {
                        timeframeCandidate = ""
                        timeframeCandidateHits = 0
                        // If OCR cannot disambiguate the toolbar, retain the M1
                        // mode selected at session start. Visual rollover below
                        // independently verifies that the chart updates every minute.
                        timeframeToApply = null
                    }

                    if ((pairWasConfirmed && !pairConfirmedForSession) ||
                        (timeframeWasConfirmed && !timeframeConfirmedForSession)
                    ) {
                        workerHandler?.post {
                            resetPredictionForMarketChange(
                                "تعذر تأكيد هوية الزوج أو إطار الرسم الحالي؛ تم إلغاء الإشارة المعلّقة."
                            )
                        }
                    }

                    if (pairToApply != null || timeframeToApply != null) {
                        workerHandler?.post {
                            try {
                                if (pairToApply != null) {
                                    val oldPair = PaperSignalJournal.activePair(this@ScreenAnalyzerService)
                                    val savedPair = PaperSignalJournal.setActivePair(this@ScreenAnalyzerService, pairToApply)
                                    if (savedPair != oldPair) {
                                        resetPredictionForMarketChange("تغيّر الزوج المكتشف من " + oldPair + " إلى " + savedPair)
                                    }
                                    pairConfirmedForSession = true
                                }
                                if (timeframeToApply != null) {
                                    MarketScreenMetadataStore.setTimeframe(this@ScreenAnalyzerService, timeframeToApply)
                                    resetPredictionForMarketChange("تغيّر إطار الرسم المكتشف إلى " + timeframeToApply)
                                    timeframeConfirmedForSession = true
                                }
                                if (pairConfirmedForSession && timeframeConfirmedForSession) {
                                    val pairNow = PaperSignalJournal.activePair(this@ScreenAnalyzerService)
                                    val timeframeNow = MarketScreenMetadataStore.timeframe(this@ScreenAnalyzerService)
                                    MarketScreenMetadataStore.setStatus(
                                        this@ScreenAnalyzerService,
                                        "تم تأكيد الزوج " + pairNow + " والإطار " + timeframeNow + " بعد قراءتين مستقلتين."
                                    )
                                }
                            } catch (error: Exception) {
                                if (pairToApply != null) pairConfirmedForSession = false
                                if (timeframeToApply != null) timeframeConfirmedForSession = false
                                MarketScreenMetadataStore.setStatus(
                                    this@ScreenAnalyzerService,
                                    error.message ?: "تعذر حفظ الزوج أو الإطار المكتشف."
                                )
                            }
                        }
                    } else if (pairConfirmedForSession && timeframeConfirmedForSession) {
                        MarketScreenMetadataStore.setStatus(
                            this@ScreenAnalyzerService,
                            "تم التحقق من الزوج والإطار الحاليين بقراءتين منفصلتين."
                        )
                    } else if (parsed.ambiguousPair || parsed.ambiguousTimeframe) {
                        MarketScreenMetadataStore.setStatus(
                            this@ScreenAnalyzerService,
                            "بيانات الزوج أو الإطار ملتبسة؛ لن يُسجل زوج غير مؤكد، ويُتحقق من M1 عبر انتقال الشمعة."
                        )
                    } else if (parsed.uniquePair != null || parsed.uniqueTimeframe != null) {
                        MarketScreenMetadataStore.setStatus(
                            this@ScreenAnalyzerService,
                            "تُراجع قراءة الزوج والإطار؛ يلزم تطابق قراءتين قبل السماح بالإشارات."
                        )
                    } else {
                        val metadataMessage =
                            if (overlayMetadataDetected &&
                                (parsed.uniquePair == null || parsed.uniqueTimeframe == null)
                            ) {
                                "استُبعد نص نافذة Q-ENGINE MAX العائمة من التعرف؛ صغّر النافذة أو حرّكها حتى يظهر اسم الزوج وإطار الرسم من Quotex بوضوح."
                            } else {
                                "لم تُقرأ هوية الزوج والإطار؛ تحليل الشموع يستمر على مخطط M1 الحالي، دون تسجيل نتائج مرتبطة بزوج غير مؤكد."
                            }
                        MarketScreenMetadataStore.setStatus(
                            this@ScreenAnalyzerService,
                            metadataMessage
                        )
                    }
                }
                .addOnFailureListener(executor) { error ->
                    // A transient OCR failure does not invalidate the visible chart session.
                    // Pair verification is required only before journaling pair-specific outcomes.
                    MarketScreenMetadataStore.setStatus(
                        this@ScreenAnalyzerService,
                        "تعذرت قراءة معلومات الرسم: " + (error.message ?: "خطأ OCR") +
                            "؛ تم تعليق الإشارات حتى عودة التحقق."
                    )
                }
                .addOnCompleteListener(executor) {
                    inputBitmap?.let { captured ->
                        if (!captured.isRecycled) captured.recycle()
                    }
                    metadataScanInFlight = false
                }
        } catch (error: Exception) {
            inputBitmap?.let { captured ->
                if (!captured.isRecycled) captured.recycle()
            }
            metadataScanInFlight = false
            // Keep the M1 session state during transient OCR failures.
            MarketScreenMetadataStore.setStatus(
                this,
                "تعذر بدء التعرف النصي: " + (error.message ?: "خطأ OCR") +
                    "؛ أُوقفت الإشارات حتى إعادة التحقق."
            )
        }
    }

    private fun clearEntryConfirmation() {
        entryConfirmationGate.reset()
        pendingEntryDecision = null
        pendingEntryTargetIntervalId = Long.MIN_VALUE
        confirmedEntryIntervalId = Long.MIN_VALUE
    }

    private fun resetPredictionForMarketChange(reason: String) {
        // Candle identities and freeze baselines are local to the current
        // verified pair/timeframe and must not leak across a market change.
        ChartVisionAnalyzer.resetTracking()
        chartMinuteAlignmentGuard.reset()
        lastVisualFingerprint = null
        captureFrameHistory.clear()
        unchangedVisualFrames = 0
        minuteLatch.reset()
        preCloseStabilityGate.reset()
        clearEntryConfirmation()
        forecastLatch.reset()
        AtlasAutoStrategySelector.reset()
        missedOpportunityMinutes = 0
        lastQualificationReason = "أُعيد بدء الانتقاء بسبب تغيير الزوج أو إطار الرسم."
        activeStrategyId = AtlasStrategySelectionStore.selectedId(this@ScreenAnalyzerService)
        latchedDecision = AtlasStrategyRouter.waitDecision(
            reason + "؛ تم إلغاء الإشارة السابقة حتى لا تنتقل بين أزواج أو أطر مختلفة.",
            0,
            activeStrategyId!!
        )
        PaperSignalJournal.invalidatePendingForPair(
            this@ScreenAnalyzerService,
            PaperSignalJournal.activePair(this@ScreenAnalyzerService)
        )
    }

    private fun visualFingerprint(
        bitmap: Bitmap,
        excludedRegion: NormalizedScreenRegion? = null
    ): Long {
        if (bitmap.width <= 0 || bitmap.height <= 0) return 0L
        val mask = excludedRegion?.toPixelBounds(bitmap.width, bitmap.height)
        var hash = -3750763034362895579L
        var sampledPixels = 0L
        // Sample the chart body, not the clock/status/toolbars. RGB555 quantization
        // tolerates harmless anti-aliasing noise while still detecting candle movement.
        val left = (bitmap.width * 0.08f).toInt()
        val right = (bitmap.width * 0.94f).toInt().coerceAtLeast(left + 1)
        val top = (bitmap.height * 0.14f).toInt()
        val bottom = (bitmap.height * 0.74f).toInt().coerceAtLeast(top + 1)
        for (row in 0 until 9) {
            val y = (top + (row + 0.5) * (bottom - top) / 9.0)
                .toInt().coerceIn(0, bitmap.height - 1)
            for (column in 0 until 13) {
                val x = (left + (column + 0.5) * (right - left) / 13.0)
                    .toInt().coerceIn(0, bitmap.width - 1)
                if (mask != null &&
                    x >= mask.left && x < mask.right &&
                    y >= mask.top && y < mask.bottom
                ) continue
                val color = bitmap.getPixel(x, y)
                val red = (color shr 19) and 0x1F
                val green = (color shr 11) and 0x1F
                val blue = (color shr 3) and 0x1F
                val quantized = (red shl 10) or (green shl 5) or blue
                hash = (hash xor quantized.toLong()) * 1099511628211L
                sampledPixels++
            }
        }
        hash = (hash xor sampledPixels) * 1099511628211L
        hash = (hash xor bitmap.width.toLong()) * 1099511628211L
        hash = (hash xor bitmap.height.toLong()) * 1099511628211L
        return hash
    }

    private fun scheduleOverlayRegionRefresh() {
        mainHandler.removeCallbacks(overlayRegionRefresh)
        mainHandler.postDelayed(overlayRegionRefresh, 32L)
    }

    private fun refreshOverlayExclusionRegion() {
        val current = overlay
        if (current == null || current.parent == null || current.width <= 0 || current.height <= 0) {
            overlayExclusionRegion = null
            return
        }

        val location = IntArray(2)
        current.getLocationOnScreen(location)
        val realMetrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        val display = windowManager?.defaultDisplay
        @Suppress("DEPRECATION")
        display?.getRealMetrics(realMetrics)

        val fallbackMetrics = resources.displayMetrics
        val screenWidth = realMetrics.widthPixels.takeIf { it > 0 } ?: fallbackMetrics.widthPixels
        val screenHeight = realMetrics.heightPixels.takeIf { it > 0 } ?: fallbackMetrics.heightPixels
        overlayExclusionRegion = NormalizedScreenRegion.fromScreenBounds(
            left = location[0],
            top = location[1],
            right = location[0] + current.width,
            bottom = location[1] + current.height,
            screenWidth = screenWidth,
            screenHeight = screenHeight
        )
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

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun setOverlayExpanded(expanded: Boolean) {
        overlayExpanded = expanded
        overlayBody?.visibility = if (expanded) View.VISIBLE else View.GONE
        overlayToggle?.text = if (expanded) "−" else "+"
        overlayParams?.width = dp(if (expanded) 292 else 182)
        val current = overlay
        val params = overlayParams
        if (current != null && params != null && current.parent != null) {
            try {
                windowManager?.updateViewLayout(current, params)
                scheduleOverlayRegionRefresh()
            } catch (_: Exception) { }
        }
    }

    private fun showOverlay() {
        if (!Settings.canDrawOverlays(this)) return
        if (overlay == null) {
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(5), dp(8), dp(5))
                background = GradientDrawable().apply {
                    setColor(android.graphics.Color.rgb(12, 20, 32))
                    cornerRadius = dp(13).toFloat()
                    setStroke(dp(1), android.graphics.Color.rgb(46, 190, 170))
                }
            }

            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val dragHandle = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
            }
            val title = TextView(this).apply {
                text = "Q-ENGINE MAX"
                textSize = 9f
                setTextColor(android.graphics.Color.rgb(46, 220, 190))
            }
            signalText = TextView(this).apply {
                text = "NO DATA · 0"
                textSize = 13f
                setPadding(dp(7), 0, dp(4), 0)
                setTextColor(android.graphics.Color.rgb(255, 200, 105))
            }
            dragHandle.addView(title, LinearLayout.LayoutParams(-2, -2))
            dragHandle.addView(signalText, LinearLayout.LayoutParams(0, -2, 1f))
            header.addView(dragHandle, LinearLayout.LayoutParams(0, dp(38), 1f))

            overlayToggle = TextView(this).apply {
                text = "+"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(android.graphics.Color.WHITE)
                setPadding(dp(8), 0, dp(8), 0)
                isClickable = true
                setOnClickListener { setOverlayExpanded(!overlayExpanded) }
            }
            header.addView(overlayToggle, LinearLayout.LayoutParams(dp(34), dp(38)))
            root.addView(header)

            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(4), 0, dp(2))
                visibility = View.GONE
            }
            detailsText = TextView(this).apply {
                textSize = 10f
                setTextColor(android.graphics.Color.LTGRAY)
                maxLines = 6
            }
            body.addView(detailsText)

            reasonText = TextView(this).apply {
                textSize = 10f
                setTextColor(android.graphics.Color.rgb(255, 202, 120))
                maxLines = 3
                setPadding(0, dp(3), 0, 0)
            }
            body.addView(reasonText)
            root.addView(body)

            // Drag the compact chip out of the way. A tap on the same handle
            // expands it; the + button also expands without moving the chip.
            var downRawX = 0f
            var downRawY = 0f
            var startX = 0
            var startY = 0
            var dragged = false
            val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
            dragHandle.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = overlayParams?.x ?: 0
                        startY = overlayParams?.y ?: 0
                        dragged = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val deltaX = (event.rawX - downRawX).toInt()
                        val deltaY = (event.rawY - downRawY).toInt()
                        if (abs(deltaX) > touchSlop || abs(deltaY) > touchSlop) dragged = true
                        if (dragged) {
                            overlayParams?.let { params ->
                                // Gravity is TOP|END: x grows to the left, y grows down.
                                params.x = (startX - deltaX).coerceAtLeast(0)
                                params.y = (startY + deltaY).coerceAtLeast(0)
                                try {
                                    windowManager?.updateViewLayout(root, params)
                                } catch (_: Exception) { }
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!dragged) setOverlayExpanded(!overlayExpanded)
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> true
                    else -> false
                }
            }

            overlay = root
            overlayBody = body
            overlayExpanded = false
            overlayParams = WindowManager.LayoutParams(
                dp(182),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(10)
                y = dp(4)
            }
        }

        try {
            if (overlay?.parent == null) {
                windowManager?.addView(overlay, overlayParams)
            }
            scheduleOverlayRegionRefresh()
        } catch (error: Exception) {
            VisionStateStore.setStatus(this, projection != null, "تعذر عرض النافذة المصغرة: " + (error.message ?: "خطأ"))
        }
    }

    private fun updateOverlay(
        analysis: VisionAnalysis,
        untilBoundaryMillis: Long,
        pair: String,
        targetEntryAtMillis: Long,
        analysisTimeMillis: Long,
        clockSynced: Boolean
    ) {
        val decision = analysis.decision
        val isPreparedSignal = decision.signal == "PREPARE_UP" || decision.signal == "PREPARE_DOWN"
        val hasSignal = decision.signal == "UP" || decision.signal == "DOWN"
        // A confirmed entry always takes display priority. PREPARE is never shown as ENTRY.
        val direction = when {
            decision.closedCandles < AtlasStrategyRouter.REQUIRED_CANDLES ||
                analysis.diagnostics.visualFreezeFrames >= 7 -> "NO DATA"
            decision.signal == "UP" -> "ENTRY CALL ↑"
            decision.signal == "DOWN" -> "ENTRY PUT ↓"
            decision.signal == "PREPARE_UP" -> "PREPARE CALL · WAIT"
            decision.signal == "PREPARE_DOWN" -> "PREPARE PUT · WAIT"
            decision.forecastDirection == "UP" -> "PRED CALL ↑ · NOT ENTRY"
            decision.forecastDirection == "DOWN" -> "PRED PUT ↓ · NOT ENTRY"
            else -> "WAIT"
        }
        signalText?.text = direction
        signalText?.setTextColor(when {
            decision.signal == "UP" || decision.signal == "PREPARE_UP" ->
                android.graphics.Color.rgb(65, 220, 145)
            decision.signal == "DOWN" || decision.signal == "PREPARE_DOWN" ->
                android.graphics.Color.rgb(255, 100, 110)
            decision.forecastDirection == "UP" -> android.graphics.Color.rgb(65, 220, 145)
            decision.forecastDirection == "DOWN" -> android.graphics.Color.rgb(255, 100, 110)
            else -> android.graphics.Color.rgb(255, 200, 105)
        })

        val entryClock = formatUtc(targetEntryAtMillis)
        val expiryClock = formatUtc(targetEntryAtMillis + 60_000L)
        val entryLabel = when {
            !clockSynced -> "توقيت Quotex UTC: غير متزامن"
            isPreparedSignal -> "توقع مبدئي فقط — لا تدخل قبل ENTRY"
            !hasSignal -> "لا يوجد دخول بعد"
            else -> "الدخول: " + entryClock + " UTC"
        }
        val secondsToEntry = ((untilBoundaryMillis + 999L) / 1_000L).coerceAtLeast(0L)

        val forecastText = when (decision.forecastDirection) {
            "UP" -> "CALL ↑"
            "DOWN" -> "PUT ↓"
            else -> "غير متاح"
        }
        val forecastEntryClock = if (decision.forecastTargetIntervalId > 0L) {
            formatUtc(decision.forecastTargetIntervalId * 60_000L)
        } else "—"
        val entryText = when (decision.signal) {
            "UP" -> "CALL مؤكدة"
            "DOWN" -> "PUT مؤكدة"
            "PREPARE_UP" -> "PREPARE CALL — انتظر ENTRY، لا تدخل الآن"
            "PREPARE_DOWN" -> "PREPARE PUT — انتظر ENTRY، لا تدخل الآن"
            else -> "WAIT — لا يوجد دخول مؤهل"
        }
        detailsText?.text =
            "نظام السوق: " + decision.marketRegime + " • الاستراتيجية: " + decision.strategyName +
                " • شموع M1: " + decision.closedCandles +
                "\nتوقع الشمعة " + forecastEntryClock + " UTC: " + forecastText +
                " • قوة الاتجاه " + decision.forecastStrength + "/100 • " +
                (if (decision.forecastLocked) "مثبّت" else "مبدئي") +
                " • " + decision.forecastGrade +
                "\nالدخول الفعلي: " + entryText +
                "\nسجل التوقعات السابق لهذا الزوج: " + decision.forecastPerformance +
                "\nتفاصيل التوقع: " + decision.forecastReason.take(220) +
                "\nجودة إعداد الدخول: " + decision.strengthScore + "/100 (ليست نسبة نجاح)" +
                "\nالأصل: " + pair + " • " + entryLabel +
                "\nصحة الجهاز: " + lastDeviceHealthText +
                "\nمراجعة الحماية والإعادة: " + decision.reason.take(260) +
                "\nحالة الاستراتيجية المختارة:\n" + decision.strategyConsensus.take(280)

        reasonText?.text = when {
            !clockSynced ->
                "بانتظار قراءتين متطابقتين لساعة UTC؛ لا تدخل الآن."
            MarketScreenMetadataStore.timeframe(this) != "M1" ->
                "اختر إطار M1 في Quotex؛ النسخة الحالية تحتاج 40 شمعة M1 مغلقة على الأقل لتصنيف السوق واختيار المحرك المستقل."
            decision.closedCandles < AtlasStrategyRouter.REQUIRED_CANDLES ->
                "اعرض 40 شمعة M1 مغلقة على الأقل؛ المحركات تحتاج الآن 35–40 شمعة تاريخية بحسب المؤشر."
            isPreparedSignal ->
                "توقع مبدئي " + (if (decision.signal == "PREPARE_UP") "CALL" else "PUT") +
                    " للدقيقة المستهدفة؛ لا تدخل حتى تظهر ENTRY بعد التأكيد."
            hasSignal ->
                "دقيقة الدخول " + entryClock + " UTC • انتهاء دقيقة " + expiryClock + " UTC."
            else ->
                decision.reason + " لا تدخل الآن؛ التوقع الاتجاهي ليس إشارة دخول تلقائية."
        } + " • التوقع ليس نسبة نجاح. • العدّ: " + secondsToEntry + " ث"

        scheduleOverlayRegionRefresh()
        showOverlay()
    }

    private fun formatUtc(epochMillis: Long): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(Date(epochMillis))

    private fun hideOverlay() {
        mainHandler.removeCallbacks(overlayRegionRefresh)
        overlayExclusionRegion = null
        try {
            if (overlay?.parent != null) windowManager?.removeView(overlay)
        } catch (_: Exception) { }
        overlay = null
        signalText = null
        detailsText = null
        reasonText = null
        overlayBody = null
        overlayToggle = null
        overlayExpanded = false
    }

    private fun stopSession(removeNotification: Boolean) {
        if (shuttingDown) return
        shuttingDown = true
        mainHandler.removeCallbacks(watchdog)

        try { virtualDisplay?.release() } catch (_: Exception) { }
        virtualDisplay = null
        try { imageReader?.setOnImageAvailableListener(null, null) } catch (_: Exception) { }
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
        signalTimingGate.reset()
        ChartVisionAnalyzer.resetTracking()
        chartMinuteAlignmentGuard.reset()
        minuteClock.reset()
        quotexClock.reset()
        activeIntervalId = Long.MIN_VALUE
        minuteLatch.reset()
        preCloseStabilityGate.reset()
        clearEntryConfirmation()
        forecastLatch.reset()
        missedOpportunityMinutes = 0
        lastQualificationReason = "تم إيقاف البحث الانتقائي."
        captureLatencySamples.clear()
        lastCaptureLatencyMs = 0L
        maxCaptureLatencyMs = 0L
        lastVisualFingerprint = null
        unchangedVisualFrames = 0
        latchedDecision = null
        metadataRecognizer?.close()
        metadataRecognizer = null
        metadataScanInFlight = false
        lastMetadataScanAt = 0L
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
        mainHandler.removeCallbacks(watchdog)
        VisionStateStore.reset(this, "تم إيقاف خدمة تحليل الشاشة")
        stopSession(removeNotification = true)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
