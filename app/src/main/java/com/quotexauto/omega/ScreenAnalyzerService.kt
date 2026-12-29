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
        private const val FRAME_INTERVAL_MS = 650L
        private const val FRAME_STALE_MS = 5500L
        private const val MAX_CAPTURE_WIDTH = 900
        private const val MAX_CAPTURE_HEIGHT = 1800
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

    private val signalTimingGate = CandleCloseSignalGate()
    private val consensusGate = SignalConsensusGate(
        windowSize = 3,
        requiredMatches = 2,
        minimumScore = BollingerMaEngine.MIN_FINAL_SCORE
    )
    private val minuteClock = MonotonicMinuteClock()
    private val quotexClock = QuotexClockSynchronizer()
    private val chartMinuteAlignmentGuard = ChartMinuteAlignmentGuard()
    private var activeIntervalId = Long.MIN_VALUE
    private val minuteLatch = MinuteSignalLatch()
    @Volatile private var latchedDecision: IndicatorDecision? = null
    private var missedOpportunityMinutes = 0
    private var lastQualificationReason = "جارٍ تحليل Bollinger Bands وEMA20/EMA40 من الشموع المرئية."
    private var lastObservedClosedTrackId = 0L
    private var stableClosedTrackFrames = 0
    private var lastArchivedClosedTrackId = 0L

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
                VisionStateStore.setStatus(this@ScreenAnalyzerService, true, message)
                mainHandler.post { reasonText?.text = message }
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
            mainHandler.post { recreateVirtualDisplay(width, height) }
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
            .setContentText("استراتيجية BB/MA فقط على M1 مع سياق M4؛ تثبيت الإشارة قبل الدخول. لا ينفذ صفقات.")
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

    private fun scaledCaptureSize(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1 to 1
        val scale = minOf(
            1.0,
            MAX_CAPTURE_WIDTH.toDouble() / width,
            MAX_CAPTURE_HEIGHT.toDouble() / height
        )
        return (width * scale).toInt().coerceAtLeast(1) to
            (height * scale).toInt().coerceAtLeast(1)
    }

    private fun beginCapture(resultCode: Int, data: Intent) {
        if (!Settings.canDrawOverlays(this)) {
            throw IllegalStateException("امنح إذن الظهور فوق التطبيقات أولاً")
        }

        val metrics = resources.displayMetrics
        val sourceWidth = metrics.widthPixels
        val sourceHeight = metrics.heightPixels
        val (width, height) = scaledCaptureSize(sourceWidth, sourceHeight)
        val density = metrics.densityDpi
        if (width <= 0 || height <= 0) throw IllegalStateException("تعذر تحديد أبعاد الشاشة")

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

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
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

        signalTimingGate.reset()
        consensusGate.reset()
        ChartVisionAnalyzer.resetTracking()
        activeIntervalId = signalTimingGate.intervalId(captureStartedAt)
        minuteLatch.reset()
        captureLatencySamples.clear()
        lastCaptureLatencyMs = 0L
        maxCaptureLatencyMs = 0L
        missedOpportunityMinutes = 0
        lastQualificationReason = "محرك M1 بإعدادين فقط؛ تثبيت اتجاه القراءة قبل الدخول."
        quotexClock.reset()
        chartMinuteAlignmentGuard.reset()
        latchedDecision = BollingerMaEngine.waitDecision(
            "اختر إطار M1؛ يفحص محرك M4 إعداد استمرار الاتجاه أو الاختراق الكاذب فقط.",
            0
        )
        lastFrameAt = 0L
        lastAnalyzedAt = 0L
        frameNumber = 0L
        analyzedFrameNumber = 0L
        lastVisualFingerprint = null
        unchangedVisualFrames = 0
        lastObservedClosedTrackId = 0L
        stableClosedTrackFrames = 0
        lastArchivedClosedTrackId = 0L
        lastMetadataScanAt = 0L
        metadataScanInFlight = false
        pairCandidate = ""
        pairCandidateHits = 0
        timeframeCandidate = ""
        timeframeCandidateHits = 0
        pairConfirmedForSession = false
        timeframeConfirmedForSession = false
        PaperSignalJournal.invalidateAllPending(this)
        MarketScreenMetadataStore.setStatus(this, "جارٍ التحقق من الزوج والإطار الحاليين قبل السماح بالإشارات")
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
            val oldReader = imageReader
            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader?.setOnImageAvailableListener({ reader -> processLatestImage(reader) }, workerHandler)
            virtualDisplay?.resize(width, height, density)
            virtualDisplay?.setSurface(imageReader?.surface)
            oldReader?.close()
            VisionStateStore.setStatus(this, true, "تغيرت أبعاد الالتقاط إلى " + width + "×" + height + "؛ أعيد ضبط محلل الرسم")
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
            val receiveElapsedNanos = SystemClock.elapsedRealtimeNanos()
            recordCaptureLatency(image.timestamp, receiveElapsedNanos)
            val elapsedNow = SystemClock.elapsedRealtime()
            val deviceNow = minuteClock.now(elapsedNow)
            val captureElapsedMillis = image.timestamp / 1_000_000L
            val captureDeviceEpoch = if (image.timestamp > 0L) {
                runCatching { minuteClock.now(captureElapsedMillis) }.getOrDefault(deviceNow)
            } else deviceNow
            val wallNow = System.currentTimeMillis()
            val clockOffsetMillis = minuteClock.wallClockOffsetMillis(wallNow, elapsedNow)
            lastFrameAt = deviceNow
            frameNumber += 1
            if (deviceNow - lastAnalyzedAt < FRAME_INTERVAL_MS) return
            lastAnalyzedAt = deviceNow
            analyzedFrameNumber += 1

            val bitmap = imageToBitmap(image)
                ?: throw IllegalStateException("وصل إطار فارغ أو غير صالح من Android")
            try {
                val fingerprint = visualFingerprint(bitmap)
                if (lastVisualFingerprint == fingerprint) unchangedVisualFrames++
                else unchangedVisualFrames = 0
                lastVisualFingerprint = fingerprint
                maybeDetectScreenMetadata(bitmap, captureDeviceEpoch)
                val detectedVision = ChartVisionAnalyzer.analyze(bitmap)
                val syncedQuotexNow = quotexClock.now(deviceNow)
                val now = syncedQuotexNow ?: deviceNow
                val quotexClockReady = quotexClock.isSynchronized(deviceNow)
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
                    val frozen = BollingerMaEngine.waitDecision(
                        "لم تتغير صورة الرسم ولم تعد ساعة UTC الظاهرة تتقدم بصورة متزامنة؛ أُوقف التحليل لاحتمال تجمّد الالتقاط.",
                        detectedVision.closedCandles.size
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
                if (!quotexClockReady &&
                    (latchedDecision?.signal == "UP" || latchedDecision?.signal == "DOWN")
                ) {
                    // A previously locked call/put must not survive expiry of the
                    // visible Quotex clock sync and reappear as a late entry.
                    minuteLatch.reset()
                    latchedDecision = BollingerMaEngine.waitDecision(
                        "انتهت صلاحية مزامنة ساعة Quotex؛ أُلغيت الإشارة السابقة حتى تعود قراءتا UTC متوافقتين.",
                        visionResult.closedCandles.size
                    )
                }
                val activePair = PaperSignalJournal.activePair(this@ScreenAnalyzerService)
                val activeTimeframe = MarketScreenMetadataStore.timeframe(this@ScreenAnalyzerService)
                val intervalId = signalTimingGate.intervalId(now)
                val chartMinuteAligned = quotexClockReady && syncedQuotexNow != null &&
                    pairConfirmedForSession && timeframeConfirmedForSession && activeTimeframe == "M1" &&
                    chartMinuteAlignmentGuard.observe(
                        intervalId = intervalId,
                        latestClosedTrackId = visionResult.closedCandles.lastOrNull()?.trackId ?: 0L,
                        currentFormingTrackId = visionResult.allCandles.lastOrNull()?.trackId ?: 0L
                    )
                val baseDecision = visionResult.preCloseDecision ?: visionResult.decision
                val selectedDecision = when {
                    !pairConfirmedForSession -> BollingerMaEngine.waitDecision(
                        "لم يتم تأكيد زوج التداول الظاهر في الرسم بقراءتين OCR؛ أُوقفت الإشارات لمنع تسجيلها على زوج خاطئ.",
                        visionResult.closedCandles.size
                    )
                    !timeframeConfirmedForSession -> BollingerMaEngine.waitDecision(
                        "لم يتم تأكيد إطار الرسم بقراءتين OCR؛ لن أتعامل مع شموع إطار غير معروف على أنها M1.",
                        visionResult.closedCandles.size
                    )
                    activeTimeframe != "M1" -> BollingerMaEngine.waitDecision(
                        "اختر إطار M1 في Quotex؛ استراتيجية BB/MA تعمل على شموع الدقيقة.",
                        visionResult.closedCandles.size
                    )
                    !quotexClockReady || syncedQuotexNow == null -> BollingerMaEngine.waitDecision(
                        "بانتظار مزامنة ساعة Quotex UTC قبل محاذاة شموع M1 مع الدقيقة الحالية.",
                        visionResult.closedCandles.size
                    )
                    !chartMinuteAligned -> BollingerMaEngine.waitDecision(
                        "ساعة UTC تقدمت، لكن الشارت لم يؤكد بعد انتقال الشمعة السابقة إلى مغلقة وظهور شمعة دقيقة جديدة؛ تم تعليق الإشارة.",
                        visionResult.closedCandles.size
                    )
                    visionResult.diagnostics.visualFreezeFrames >= 7 -> BollingerMaEngine.waitDecision(
                        "الرسم متجمّد؛ تم إيقاف تحليل BB/MA حتى تعود بيانات الشموع للتحديث.",
                        visionResult.closedCandles.size
                    )
                    else -> {
                        val liveFormingCandle = visionResult.allCandles.lastOrNull()
                        BollingerMaEngine.evaluate(
                            visibleClosedCandles = visionResult.closedCandles,
                            formingCandle = liveFormingCandle,
                            quotexNowMillis = syncedQuotexNow,
                            activePair = activePair,
                            context = this@ScreenAnalyzerService,
                            diagnosticBase = baseDecision.copy(
                                closedCandles = visionResult.closedCandles.size
                            )
                        )
                    }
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
                    consensusGate.reset()
                    val preparedForThisMinute = minuteLatch.decisionFor(intervalId)
                    if (preparedForThisMinute != null) {
                        missedOpportunityMinutes = 0
                        lastQualificationReason = "تم العثور على فرصة BB/MA اجتازت شروط الدخول قبل افتتاح هذه الدقيقة."
                        latchedDecision = preparedForThisMinute
                    } else {
                        missedOpportunityMinutes += 1
                        latchedDecision = BollingerMaEngine.waitDecision(
                            "لم يكتمل إعداد BB/MA في النافذة السابقة؛ تم تجاوز هذه الدقيقة ويستمر الفحص دون فرض إشارة.",
                            0
                        )
                    }
                }

                val inSignalWindow = signalTimingGate.isInPublishWindow(now)
                val liveCandidate = if (inSignalWindow) {
                    rawAnalysis.preCloseDecision ?: rawAnalysis.decision
                } else rawAnalysis.decision
                var publishSignalNow = false
                val hasDirection = liveCandidate.signal == "UP" || liveCandidate.signal == "DOWN"
                val nextIntervalId = intervalId + 1L
                val historyReady = activeTimeframe == "M1" &&
                    visionResult.closedCandles.size >= BollingerMaEngine.REQUIRED_CANDLES
                val visualReady =
                    diagnostics.visualFreezeFrames < 7 &&
                        diagnostics.acceptedCandles >= 4 &&
                        diagnostics.detectionQuality >= 0.55 &&
                        diagnostics.geometryQuality >= 0.55
                val candidateQualified =
                    quotexClockReady &&
                        chartMinuteAligned &&
                        hasDirection &&
                        liveCandidate.strengthScore >= BollingerMaEngine.MIN_FINAL_SCORE &&
                        historyReady &&
                        visualReady

                if (inSignalWindow && !minuteLatch.isLockedFor(nextIntervalId)) {
                    val consensusInput = if (candidateQualified) liveCandidate else liveCandidate.copy(
                        signal = "SCAN",
                        strengthScore = 0,
                        reason = when {
                            activeTimeframe != "M1" -> "اختر إطار M1؛ استراتيجية BB/MA تعمل على شموع الدقيقة مباشرة."
                            !quotexClockReady -> "بانتظار مزامنة توقيت UTC الظاهر في Quotex."
                            !chartMinuteAligned -> "ساعة UTC تقدمت لكن انتقال الشمعة على الرسم لم يتأكد بعد."
                            !historyReady -> "يلزم ظهور " + BollingerMaEngine.REQUIRED_CANDLES + " شمعة M1 مغلقة وقراءة شمعة جارية؛ وسّع الرسم للخلف إن لزم."
                            !visualReady -> "جودة قراءة الشموع غير كافية؛ أعد ضبط الرسم."
                            else -> "لم تكتمل شروط BB/MA بعد."
                        }
                    )
                    lastQualificationReason = consensusInput.reason
                    val confirmedCandidate = consensusGate.observe(consensusInput)

                    if (signalTimingGate.isFinalizationTime(now)) {
                        val finalCandidate = confirmedCandidate?.takeIf {
                            candidateQualified &&
                                it.signal == liveCandidate.signal
                        }
                        if (finalCandidate != null &&
                            finalCandidate.strengthScore >= BollingerMaEngine.MIN_FINAL_SCORE) {
                            val locked = finalCandidate.copy(
                                reason = finalCandidate.reason +
                                    " الإشارة تثبت قبل موعد الدخول بخمس ثوانٍ بتوقيت UTC المقروء من Quotex."
                            )
                            if (minuteLatch.lock(nextIntervalId, locked)) {
                                latchedDecision = locked
                                publishSignalNow = true
                                consensusGate.reset()
                                missedOpportunityMinutes = 0
                            }
                        } else {
                            lastQualificationReason =
                                "لم يثبت اتجاه M1 في ثلاث قراءات متوافقة أو لم تتزامن ساعة Quotex؛ لن نصدر إشارة متأخرة."
                        }
                    }
                } else if (signalTimingGate.isDeadlineMissed(now) &&
                    !minuteLatch.isLockedFor(nextIntervalId)) {
                    consensusGate.reset()
                }

                val stableDecision = latchedDecision ?: BollingerMaEngine.waitDecision(
                    "بانتظار اكتمال قراءات كافية لتثبيت أول إشارة.",
                    0
                )
                val hasLockedSignal =
                    (stableDecision.signal == "UP" || stableDecision.signal == "DOWN") &&
                        (minuteLatch.isLockedFor(intervalId) || minuteLatch.isLockedFor(nextIntervalId))
                val hasLiveCandidate =
                    rawAnalysis.decision.signal == "UP" || rawAnalysis.decision.signal == "DOWN"
                val displayDecision = when {
                    !pairConfirmedForSession || !timeframeConfirmedForSession ->
                        BollingerMaEngine.waitDecision(
                            MarketScreenMetadataStore.status(this@ScreenAnalyzerService).takeIf {
                                it.isNotBlank()
                            } ?: "الزوج أو الإطار الحالي غير مؤكدين من الشاشة؛ لا توجد إشارة دخول صالحة.",
                            rawAnalysis.closedCandles.size
                        )
                    !quotexClockReady -> BollingerMaEngine.waitDecision(
                        "ساعة Quotex UTC غير متزامنة؛ لا أعرض إشارة دخول قبل قراءتين حديثتين ومتوافقتين من الشاشة.",
                        rawAnalysis.closedCandles.size
                    ).copy(
                        marketRegime = rawAnalysis.decision.marketRegime,
                        strategyConsensus = rawAnalysis.decision.strategyConsensus
                    )
                    !chartMinuteAligned -> BollingerMaEngine.waitDecision(
                        "توقيت الشاشة تحرّك، لكن هوية الشمعة المغلقة والجارية لم تتطابق بعد مع الدقيقة الحالية؛ لا أعرض إشارة متأخرة.",
                        rawAnalysis.closedCandles.size
                    ).copy(
                        marketRegime = rawAnalysis.decision.marketRegime,
                        strategyConsensus = rawAnalysis.decision.strategyConsensus
                    )
                    hasLockedSignal -> stableDecision
                    hasLiveCandidate -> rawAnalysis.decision.copy(
                        signal = "SCAN",
                        directionBias = rawAnalysis.decision.directionBias + " — مرشح فني غير مقفل",
                        reason = rawAnalysis.decision.reason +
                            " هذا توافق فني حي وليس إشارة دخول؛ ينتظر المحرك نافذة تثبيت التوقيت قبل إعلان UP/DOWN."
                    )
                    else -> rawAnalysis.decision
                }
                val analysis = rawAnalysis.copy(
                    diagnostics = diagnostics,
                    decision = displayDecision
                )

                // Resolve or create paper outcomes only when the visible M1 history
                // is complete, evenly spaced, fresh and image-quality checked.
                val journalInputValid = quotexClockReady && syncedQuotexNow != null &&
                    chartMinuteAligned &&
                    pairConfirmedForSession && timeframeConfirmedForSession &&
                    activeTimeframe == "M1" &&
                    diagnostics.visualFreezeFrames < 7 &&
                    diagnostics.acceptedCandles >= 4 &&
                    diagnostics.detectionQuality >= 0.55 &&
                    diagnostics.geometryQuality >= 0.55 &&
                    rawAnalysis.closedCandles.size >= BollingerMaEngine.REQUIRED_CANDLES &&
                    (rawAnalysis.allCandles.lastOrNull()?.trackId ?: 0L) > 0L &&
                    BollingerMaEngine.mapClosedBarsToQuotexMinutes(
                        rawAnalysis.closedCandles, syncedQuotexNow
                    ) != null

                // Archive each completed screen-derived M1 candle once, after
                // the same visual identity has remained stable across two frames.
                // These relative chart coordinates are observation-only, never CSV
                // training labels or official broker OHLC.
                if (journalInputValid) {
                    val latestClosed = rawAnalysis.closedCandles.lastOrNull()
                    val closedTrackId = latestClosed?.trackId ?: 0L
                    if (closedTrackId > 0L) {
                        if (closedTrackId == lastObservedClosedTrackId) {
                            stableClosedTrackFrames++
                        } else {
                            lastObservedClosedTrackId = closedTrackId
                            stableClosedTrackFrames = 1
                        }
                        if (stableClosedTrackFrames >= 2 &&
                            closedTrackId != lastArchivedClosedTrackId &&
                            latestClosed != null
                        ) {
                            val latestClosedOpenTime =
                                Math.floorDiv(syncedQuotexNow!!, 60_000L) * 60_000L - 60_000L
                            runCatching {
                                PairLearningRepository.recordScreenClosedCandle(
                                    applicationContext,
                                    activePair,
                                    activeTimeframe,
                                    latestClosedOpenTime,
                                    latestClosed
                                )
                            }.onSuccess {
                                lastArchivedClosedTrackId = closedTrackId
                            }
                        }
                    } else {
                        lastObservedClosedTrackId = 0L
                        stableClosedTrackFrames = 0
                    }
                }

                // Journal a new paper signal only once at the lock event, never on
                // every changing internal frame.
                if (journalInputValid) {
                    PaperSignalJournal.onAnalysis(
                        applicationContext,
                        stableDecision,
                        rawAnalysis.closedCloses,
                        now,
                        recordNewSignal = publishSignalNow &&
                            (stableDecision.signal == "UP" || stableDecision.signal == "DOWN"),
                        targetIntervalId = if (publishSignalNow) nextIntervalId else intervalId,
                        entryValue = rawAnalysis.allCandles.lastOrNull()?.close,
                        expiresAt = if (publishSignalNow) {
                            (nextIntervalId + 1L) * 60_000L
                        } else {
                            now + 60_000L
                        },
                        displayNow = wallNow,
                        closedCandles = rawAnalysis.closedCandles,
                        targetTrackId = rawAnalysis.allCandles.lastOrNull()?.trackId ?: 0L,
                        observedIntervalId = intervalId
                    )
                }

                val signalTargetInterval = when {
                    minuteLatch.isLockedFor(intervalId) -> intervalId
                    minuteLatch.isLockedFor(intervalId + 1L) -> intervalId + 1L
                    else -> intervalId + 1L
                }
                val targetEntryAt = signalTargetInterval * 60_000L
                val entryClockText = formatUtc(targetEntryAt)
                val expiryClockText = formatUtc(targetEntryAt + 60_000L)
                val status = when {
                    diagnostics.visualFreezeFrames >= 7 ->
                        "الرسم متجمّد؛ حرّك الرسم أو أعد تشغيل الالتقاط."
                    !pairConfirmedForSession ->
                        "بانتظار تأكيد زوج التداول الحالي من قراءتين OCR."
                    !timeframeConfirmedForSession ->
                        "بانتظار تأكيد إطار الرسم من قراءتين OCR."
                    activeTimeframe != "M1" ->
                        "اختر إطار M1 في Quotex؛ المحرك يستخدم 40 شمعة M1 مغلقة وقراءة شمعة جارية."
                    !quotexClockReady ->
                        "بانتظار قراءتين متطابقتين لساعة UTC في Quotex."
                    !chartMinuteAligned ->
                        "بانتظار تأكيد انتقال الشمعة على الرسم مع الدقيقة UTC الحالية."
                    visionResult.closedCandles.size < BollingerMaEngine.REQUIRED_CANDLES ->
                        "شموع M1 المغلقة: " + visionResult.closedCandles.size + "/" + BollingerMaEngine.REQUIRED_CANDLES +
                            "؛ وسّع الرسم لإظهار " + BollingerMaEngine.REQUIRED_CANDLES + " شمعة على الأقل."
                    publishSignalNow ->
                        "إشارة " + (if (stableDecision.signal == "UP") "صعود" else "هبوط") +
                            "؛ دخول " + entryClockText + " UTC، انتهاء " + expiryClockText + "."
                    inSignalWindow ->
                        "ينفذ الاستراتيجية المختارة بعد تصنيف النظام؛ يثبت الإشارة قبل الدقيقة التالية بخمس ثوانٍ."
                    hasLiveCandidate && !hasLockedSignal ->
                        "مرشح فني قوي مكتمل الشروط؛ بانتظار نافذة تثبيت الدخول. لا تدخل قبل ظهور الإشارة المقفلة."
                    signalTimingGate.isDeadlineMissed(now) &&
                        !minuteLatch.isLockedFor(intervalId + 1L) ->
                        "لم يكتمل إعداد BB/MA؛ يستمر الفحص للدقيقة التالية."
                    stableDecision.signal == "UP" || stableDecision.signal == "DOWN" ->
                        "إشارة الدقيقة " + entryClockText + " UTC؛ مدة الصفقة دقيقة واحدة."
                    else ->
                        "تحليل BB/MA فقط؛ لا تدخل قبل ظهور إشارة مقفلة."
                }
                VisionStateStore.write(
                    this@ScreenAnalyzerService,
                    true,
                    status,
                    analysis.detectedCandles,
                    displayDecision,
                    diagnostics,
                    null,
                    null,
                    if (quotexClockReady) {
                        "ساعة UTC مقروءة من شاشة Quotex؛ فرق التقدير عن Android: " +
                            (quotexClock.offsetMillis(deviceNow) ?: 0L) + " ms."
                    } else {
                        "ساعة UTC المقروءة من شاشة Quotex غير متزامنة؛ تم تعليق إشارات الدخول."
                    },
                    CaptureLatencyStats(
                        lastMs = lastCaptureLatencyMs,
                        averageMs = if (captureLatencySamples.isEmpty()) 0L else captureLatencySamples.average().toLong(),
                        maxMs = maxCaptureLatencyMs,
                        samples = captureLatencySamples.size
                    ),
                    clockOffsetMillis
                )
                val targetIntervalForOverlay = when {
                    (stableDecision.signal == "UP" || stableDecision.signal == "DOWN") &&
                        minuteLatch.isLockedFor(intervalId) -> intervalId
                    (stableDecision.signal == "UP" || stableDecision.signal == "DOWN") &&
                        minuteLatch.isLockedFor(intervalId + 1L) -> intervalId + 1L
                    else -> intervalId + 1L
                }
                val overlayTargetEntryAt = targetIntervalForOverlay * 60_000L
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
     * Image.timestamp and elapsedRealtimeNanos share Android's monotonic
     * timestamp domain. Their difference estimates frame-to-callback latency.
     * Keep a rolling one-minute sample window to avoid a single old spike
     * dominating the average for the rest of the session.
     */
    private fun recordCaptureLatency(frameTimestampNanos: Long, receivedAtNanos: Long) {
        if (frameTimestampNanos <= 0L || receivedAtNanos < frameTimestampNanos) return
        val latency = (receivedAtNanos - frameTimestampNanos) / 1_000_000L
        if (latency > 60_000L) return
        lastCaptureLatencyMs = latency
        maxCaptureLatencyMs = maxOf(maxCaptureLatencyMs, latency)
        captureLatencySamples.add(latency)
        if (captureLatencySamples.size > 60) captureLatencySamples.removeAt(0)
    }

    private fun maybeDetectScreenMetadata(bitmap: Bitmap, now: Long) {
        if (metadataScanInFlight || now - lastMetadataScanAt < 5_000L) return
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
                        pairConfirmedForSession = false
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
                        timeframeConfirmedForSession = false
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
                            "بيانات الزوج أو الإطار ملتبسة؛ أُوقفت الإشارات حتى يظهر اختيار واحد واضح."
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
                                "استُبعد نص نافذة Q-LENS العائمة من التعرف؛ صغّر النافذة أو حرّكها حتى يظهر اسم الزوج وإطار الرسم من Quotex بوضوح."
                            } else {
                                "لم تُقرأ هوية الزوج والإطار من الشاشة؛ لا تُصدر إشارة على بيانات غير مؤكدة."
                            }
                        MarketScreenMetadataStore.setStatus(
                            this@ScreenAnalyzerService,
                            metadataMessage
                        )
                    }
                }
                .addOnFailureListener(executor) { error ->
                    val hadConfirmedIdentity = pairConfirmedForSession || timeframeConfirmedForSession
                    pairConfirmedForSession = false
                    timeframeConfirmedForSession = false
                    pairCandidate = ""
                    pairCandidateHits = 0
                    timeframeCandidate = ""
                    timeframeCandidateHits = 0
                    if (hadConfirmedIdentity) {
                        workerHandler?.post {
                            resetPredictionForMarketChange(
                                "فشل OCR في التحقق من الزوج أو الإطار؛ أُلغيت الإشارة السابقة."
                            )
                        }
                    }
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
            val hadConfirmedIdentity = pairConfirmedForSession || timeframeConfirmedForSession
            pairConfirmedForSession = false
            timeframeConfirmedForSession = false
            pairCandidate = ""
            pairCandidateHits = 0
            timeframeCandidate = ""
            timeframeCandidateHits = 0
            if (hadConfirmedIdentity) {
                resetPredictionForMarketChange(
                    "تعذر بدء OCR للتحقق من الزوج والإطار؛ تم إيقاف الإشارات حتى قراءتين جديدتين."
                )
            }
            MarketScreenMetadataStore.setStatus(
                this,
                "تعذر بدء التعرف النصي: " + (error.message ?: "خطأ OCR") +
                    "؛ أُوقفت الإشارات حتى إعادة التحقق."
            )
        }
    }

    private fun resetPredictionForMarketChange(reason: String) {
        // Candle identities and freeze baselines are local to the current
        // verified pair/timeframe and must not leak across a market change.
        ChartVisionAnalyzer.resetTracking()
        chartMinuteAlignmentGuard.reset()
        lastVisualFingerprint = null
        unchangedVisualFrames = 0
        lastObservedClosedTrackId = 0L
        stableClosedTrackFrames = 0
        lastArchivedClosedTrackId = 0L
        consensusGate.reset()
        minuteLatch.reset()
        missedOpportunityMinutes = 0
        lastQualificationReason = "أُعيد بدء الانتقاء بسبب تغيير الزوج أو إطار الرسم."
        latchedDecision = BollingerMaEngine.waitDecision(
            reason + "؛ تم إلغاء الإشارة السابقة حتى لا تنتقل بين أزواج أو أطر مختلفة.",
            0
        )
        PaperSignalJournal.invalidatePendingForPair(
            this@ScreenAnalyzerService,
            PaperSignalJournal.activePair(this@ScreenAnalyzerService)
        )
    }

    private fun visualFingerprint(bitmap: Bitmap): Long {
        if (bitmap.width <= 0 || bitmap.height <= 0) return 0L
        var hash = -3750763034362895579L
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
                val color = bitmap.getPixel(x, y)
                val red = (color shr 19) and 0x1F
                val green = (color shr 11) and 0x1F
                val blue = (color shr 3) and 0x1F
                val quantized = (red shl 10) or (green shl 5) or blue
                hash = (hash xor quantized.toLong()) * 1099511628211L
            }
        }
        hash = (hash xor bitmap.width.toLong()) * 1099511628211L
        hash = (hash xor bitmap.height.toLong()) * 1099511628211L
        return hash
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
                text = "Q-LENS"
                textSize = 9f
                setTextColor(android.graphics.Color.rgb(46, 220, 190))
            }
            signalText = TextView(this).apply {
                text = "SCAN · 0"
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
            if (overlay?.parent == null) windowManager?.addView(overlay, overlayParams)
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
        val hasSignal = decision.signal == "UP" || decision.signal == "DOWN"
        val direction = when (decision.signal) {
            "UP" -> "صعود ↑"
            "DOWN" -> "هبوط ↓"
            else -> "تحليل"
        }
        signalText?.text = direction
        signalText?.setTextColor(when (decision.signal) {
            "UP" -> android.graphics.Color.rgb(65, 220, 145)
            "DOWN" -> android.graphics.Color.rgb(255, 100, 110)
            else -> android.graphics.Color.rgb(255, 200, 105)
        })

        val entryClock = formatUtc(targetEntryAtMillis)
        val expiryClock = formatUtc(targetEntryAtMillis + 60_000L)
        val entryLabel = when {
            !clockSynced -> "توقيت Quotex UTC: غير متزامن"
            !hasSignal -> "لا يوجد دخول بعد"
            else -> "الدخول: " + entryClock + " UTC"
        }
        val secondsToEntry = ((untilBoundaryMillis + 999L) / 1_000L).coerceAtLeast(0L)

        detailsText?.text =
            "نظام السوق: " + decision.marketRegime + " • الاستراتيجية: " + decision.strategyName +
                " • شموع M1: " + decision.closedCandles +
                "\nالأصل: " + pair + " • " + entryLabel +
                "\nحالة الإعدادين:\n" + decision.strategyConsensus.take(520)

        reasonText?.text = when {
            !clockSynced ->
                "بانتظار قراءتين متطابقتين لساعة UTC؛ لا تدخل الآن."
            MarketScreenMetadataStore.timeframe(this) != "M1" ->
                "اختر إطار M1 في Quotex؛ المحرك يقرأ 40 شمعة M1 مغلقة وسياق M4."
            decision.closedCandles < BollingerMaEngine.REQUIRED_CANDLES ->
                "يلزم ظهور 40 شمعة M1 مغلقة؛ وسّع الرسم للخلف."
            hasSignal ->
                "دقيقة الدخول " + entryClock + " UTC • انتهاء دقيقة " + expiryClock + " UTC."
            else ->
                decision.reason + " لا تدخل الآن؛ إعداد BB/MA لم يعطيا تأكيدًا صالحًا."
        } + " • العدّ: " + secondsToEntry + " ث"

        showOverlay()
    }

    private fun mapClosedBarsToQuotexMinutes(
        candles: List<VisualCandle>,
        quotexNowMillis: Long
    ): List<ScreenM1Candle>? {
        if (candles.size < FourMinuteTrendEntryEngine.MIN_M1_CANDLES ||
            quotexNowMillis <= 0L || candles.any {
                !it.open.isFinite() || !it.high.isFinite() || !it.low.isFinite() ||
                    !it.close.isFinite() || it.high <= it.low ||
                    it.high < maxOf(it.open, it.close) || it.low > minOf(it.open, it.close)
            }) return null
        val ordered = candles.sortedBy { it.x }
        if (ordered.zipWithNext().any { it.first.x >= it.second.x }) return null
        val lastClosedMinute = Math.floorDiv(quotexNowMillis, 60_000L) * 60_000L - 60_000L
        val firstMinute = lastClosedMinute - (ordered.size - 1L) * 60_000L
        return ordered.mapIndexed { index, candle ->
            ScreenM1Candle(
                timestampMillis = firstMinute + index * 60_000L,
                open = candle.open, high = candle.high, low = candle.low, close = candle.close
            )
        }
    }

    private fun formatUtc(epochMillis: Long): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(Date(epochMillis))

    private fun hideOverlay() {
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
        consensusGate.reset()
        ChartVisionAnalyzer.resetTracking()
        minuteClock.reset()
        quotexClock.reset()
        activeIntervalId = Long.MIN_VALUE
        minuteLatch.reset()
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
