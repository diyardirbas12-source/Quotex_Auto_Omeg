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
        private const val FRAME_INTERVAL_MS = 850L
        private const val FRAME_STALE_MS = 5500L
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
    private var lastArchivedScreenMinuteKey = ""
    private var m1HistoryPair = ""
    private val screenM1History = mutableListOf<ScreenM1Candle>()
    private var metadataRecognizer: TextRecognizer? = null
    @Volatile private var metadataScanInFlight = false
    private var lastMetadataScanAt = 0L
    private var pairCandidate = ""
    private var pairCandidateHits = 0
    private var timeframeCandidate = ""
    private var timeframeCandidateHits = 0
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
        minimumScore = FiveMinuteTrendEntryEngine.MIN_ENTRY_SCORE
    )
    private val minuteClock = MonotonicMinuteClock()
    private val quotexClock = QuotexClockSynchronizer()
    private var activeIntervalId = Long.MIN_VALUE
    private val minuteLatch = MinuteSignalLatch()
    @Volatile private var latchedDecision: IndicatorDecision? = null
    private var missedOpportunityMinutes = 0
    private var lastQualificationReason = "جارٍ تحليل السوق وانتظار أول فرصة تستوفي شروط الانتقاء القوي."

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
            .setContentText("استراتيجية واحدة: M5 EMA20/50 وM1 دعم/مقاومة وزخم. لا ينفذ صفقات.")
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
            throw IllegalStateException("امنح إذن الظهور فوق التطبيقات أولاً")
        }

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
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

        signalTimingGate.reset()
        consensusGate.reset()
        ChartVisionAnalyzer.resetTracking()
        activeIntervalId = signalTimingGate.intervalId(captureStartedAt)
        minuteLatch.reset()
        captureLatencySamples.clear()
        lastCaptureLatencyMs = 0L
        maxCaptureLatencyMs = 0L
        missedOpportunityMinutes = 0
        lastQualificationReason = "يحلل اتجاه M5 ثم ينتظر اجتماع شروط الدخول على M1."
        screenM1History.clear()
        m1HistoryPair = ""
        lastArchivedScreenMinuteKey = ""
        quotexClock.reset()
        latchedDecision = IndicatorEngine.waitDecision(
            "اختر إطار M1؛ سيُبنى اتجاه M5 داخليًا من شموع الدقيقة المحفوظة.",
            0
        )
        lastFrameAt = 0L
        lastAnalyzedAt = 0L
        frameNumber = 0L
        analyzedFrameNumber = 0L
        lastVisualFingerprint = null
        unchangedVisualFrames = 0
        lastArchivedScreenMinuteKey = ""
        screenM1History.clear()
        m1HistoryPair = ""
        lastMetadataScanAt = 0L
        metadataScanInFlight = false
        pairCandidate = ""
        pairCandidateHits = 0
        timeframeCandidate = ""
        timeframeCandidateHits = 0
        MarketScreenMetadataStore.setStatus(this, "جارٍ التعرف تلقائياً على الزوج والإطار من شاشة الرسم")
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
            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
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
                maybeDetectScreenMetadata(bitmap, deviceNow)
                val detectedVision = ChartVisionAnalyzer.analyze(bitmap)
                val visionResult = if (unchangedVisualFrames >= 7) {
                    val frozen = IndicatorEngine.waitDecision(
                        "تكررت بصمة صورة الشاشة دون أي تغير لعدة إطارات؛ أوقفت التحليل لمنع استخدام رسم متجمّد أو صورة قديمة.",
                        detectedVision.closedCandles.size
                    )
                    detectedVision.copy(
                        decision = frozen,
                        preCloseDecision = frozen,
                        diagnostics = detectedVision.diagnostics.copy(visualFreezeFrames = unchangedVisualFrames)
                    )
                } else {
                    detectedVision.copy(
                        diagnostics = detectedVision.diagnostics.copy(visualFreezeFrames = unchangedVisualFrames)
                    )
                }
                val now = quotexClock.now(deviceNow) ?: deviceNow
                val quotexClockReady = quotexClock.isSynchronized(deviceNow)
                val activePair = PaperSignalJournal.activePair(this@ScreenAnalyzerService)
                if (activePair != m1HistoryPair) {
                    screenM1History.clear()
                    m1HistoryPair = activePair
                    lastArchivedScreenMinuteKey = ""
                }
                val activeTimeframe = MarketScreenMetadataStore.timeframe(this@ScreenAnalyzerService)
                val baseDecision = visionResult.preCloseDecision ?: visionResult.decision
                val minuteHistory = if (activeTimeframe == "M1") {
                    updateM1History(
                        visionResult.closedCandles,
                        now,
                        activePair,
                        unchangedVisualFrames < 7
                    )
                } else {
                    emptyList()
                }
                val singleStrategyDecision = if (activeTimeframe == "M1") {
                    FiveMinuteTrendEntryEngine.evaluate(
                        minuteHistory,
                        visionResult.allCandles.lastOrNull(),
                        baseDecision.copy(closedCandles = minuteHistory.size)
                    )
                } else {
                    IndicatorEngine.waitDecision(
                        "اختر إطار M1 في Quotex؛ اتجاه M5 سيُحسب داخليًا من سجل شموع الدقيقة.",
                        visionResult.closedCandles.size
                    )
                }
                val rawAnalysis = visionResult.copy(
                    decision = singleStrategyDecision,
                    preCloseDecision = singleStrategyDecision
                )
                val diagnostics = rawAnalysis.diagnostics.copy(
                    frameNumber = frameNumber,
                    lastFrameAt = wallNow,
                    analyzedFrameNumber = analyzedFrameNumber
                )
                val intervalId = signalTimingGate.intervalId(now)
                if (intervalId != activeIntervalId) {
                    activeIntervalId = intervalId
                    consensusGate.reset()
                    val preparedForThisMinute = minuteLatch.decisionFor(intervalId)
                    if (preparedForThisMinute != null) {
                        missedOpportunityMinutes = 0
                        lastQualificationReason = "تم العثور على فرصة اجتازت شروط الانتقاء قبل افتتاح هذه الدقيقة."
                        latchedDecision = preparedForThisMinute
                    } else {
                        missedOpportunityMinutes += 1
                        latchedDecision = IndicatorEngine.waitDecision(
                            "لم تظهر فرصة قوية في النافذة السابقة؛ تم تجاوز هذه الدقيقة. يستمر البحث دون إصدار إشارة ضعيفة.",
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
                val m5Count = FiveMinuteTrendEntryEngine.aggregateFiveMinute(minuteHistory).size
                val historyReady = activeTimeframe == "M1" &&
                    minuteHistory.size >= FiveMinuteTrendEntryEngine.MIN_M1_CANDLES &&
                    m5Count >= FiveMinuteTrendEntryEngine.MIN_M5_CANDLES
                val visualReady =
                    diagnostics.visualFreezeFrames < 7 &&
                        diagnostics.acceptedCandles >= 4 &&
                        diagnostics.detectionQuality >= 0.55 &&
                        diagnostics.geometryQuality >= 0.55
                val candidateQualified =
                    quotexClockReady &&
                        hasDirection &&
                        liveCandidate.strengthScore >= FiveMinuteTrendEntryEngine.MIN_ENTRY_SCORE &&
                        historyReady &&
                        visualReady

                if (inSignalWindow && !minuteLatch.isLockedFor(nextIntervalId)) {
                    val consensusInput = if (candidateQualified) liveCandidate else liveCandidate.copy(
                        signal = "SCAN",
                        strengthScore = 0,
                        reason = when {
                            activeTimeframe != "M1" -> "اختر إطار M1؛ اتجاه M5 يُحسب داخليًا."
                            !quotexClockReady -> "بانتظار مزامنة توقيت UTC الظاهر في Quotex."
                            !historyReady -> "يلزم سجل M1 متصل يكفي لبناء 50 شمعة M5 وتأكيد EMA50."
                            !visualReady -> "جودة قراءة الشموع غير كافية؛ أعد ضبط الرسم."
                            else -> "لم تجتمع شروط استراتيجية M5/M1 بعد."
                        }
                    )
                    lastQualificationReason = consensusInput.reason
                    val confirmedCandidate = consensusGate.observe(consensusInput)

                    if (signalTimingGate.isFinalizationTime(now)) {
                        val finalCandidate = confirmedCandidate?.takeIf {
                            candidateQualified && it.signal == liveCandidate.signal
                        }
                        if (finalCandidate != null &&
                            finalCandidate.strengthScore >= FiveMinuteTrendEntryEngine.MIN_ENTRY_SCORE) {
                            val locked = finalCandidate.copy(
                                reason = finalCandidate.reason +
                                    " الإشارة تثبت قبل موعد الدخول بعشر ثوانٍ بتوقيت UTC المقروء من Quotex."
                            )
                            if (minuteLatch.lock(nextIntervalId, locked)) {
                                latchedDecision = locked
                                publishSignalNow = true
                                consensusGate.reset()
                                missedOpportunityMinutes = 0
                            }
                        } else {
                            lastQualificationReason =
                                "لم تكتمل شروط استراتيجية M5/M1 أو لم تتزامن ساعة Quotex عند موعد التثبيت؛ لن نصدر إشارة متأخرة."
                        }
                    }
                } else if (signalTimingGate.isDeadlineMissed(now) &&
                    !minuteLatch.isLockedFor(nextIntervalId)) {
                    consensusGate.reset()
                }

                val stableDecision = latchedDecision ?: IndicatorEngine.waitDecision(
                    "بانتظار اكتمال قراءات كافية لتثبيت أول إشارة.",
                    0
                )
                val displayDecision = stableDecision
                val analysis = rawAnalysis.copy(
                    diagnostics = diagnostics,
                    decision = displayDecision
                )

                // Journal a new paper signal only once at the lock event, never on
                // every changing internal frame.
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
                    closedCandles = rawAnalysis.closedCandles
                )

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
                    activeTimeframe != "M1" ->
                        "اختر شموع M1 في Quotex؛ يتم تكوين اتجاه M5 داخليًا."
                    !quotexClockReady ->
                        "بانتظار قراءتين متطابقتين لساعة UTC في Quotex."
                    minuteHistory.size < FiveMinuteTrendEntryEngine.MIN_M1_CANDLES ->
                        "سجل الدقيقة غير مكتمل: " + minuteHistory.size + "/" + FiveMinuteTrendEntryEngine.MIN_M1_CANDLES + "."
                    m5Count < FiveMinuteTrendEntryEngine.MIN_M5_CANDLES ->
                        "بانتظار اكتمال 50 شمعة M5 لتأكيد EMA50."
                    publishSignalNow ->
                        "إشارة " + (if (stableDecision.signal == "UP") "صعود" else "هبوط") +
                            "؛ دخول " + entryClockText + " UTC، انتهاء " + expiryClockText + "."
                    inSignalWindow ->
                        "يفحص اتجاه M5 وارتداد M1؛ يثبت الإشارة قبل الدخول بعشر ثوانٍ."
                    signalTimingGate.isDeadlineMissed(now) &&
                        !minuteLatch.isLockedFor(intervalId + 1L) ->
                        "لم تتكوّن إشارة M5/M1 مناسبة؛ يستمر التحليل للدقيقة التالية."
                    stableDecision.signal == "UP" || stableDecision.signal == "DOWN" ->
                        "إشارة الدقيقة " + entryClockText + " UTC؛ مدة الصفقة دقيقة واحدة."
                    else ->
                        "تحليل مستمر لاستراتيجية M5/M1 الوحيدة؛ لا تدخل قبل ظهور إشارة."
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
                        "لا توجد مزامنة OCR مستقرة لساعة Quotex UTC؛ لن يصدر التطبيق إشارة دخول غير متزامنة."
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
        val maxDimension = 1_280
        val scale = minOf(1.0, maxDimension.toDouble() / maxOf(bitmap.width, bitmap.height))
        val targetWidth = maxOf(320, (bitmap.width * scale).toInt())
        val targetHeight = maxOf(320, (bitmap.height * scale).toInt())
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        val inputBitmap = if (scaled === bitmap) bitmap.copy(Bitmap.Config.ARGB_8888, false) else scaled
        val recognizer = metadataRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .also { metadataRecognizer = it }
        val executor = ContextCompat.getMainExecutor(this)
        try {
            recognizer.process(InputImage.fromBitmap(inputBitmap, 0))
                .addOnSuccessListener(executor) { recognized ->
                    if (projection == null || shuttingDown) return@addOnSuccessListener
                    val clockSynced = quotexClock.observe(recognized.text, now)
                    if (clockSynced) {
                        MarketScreenMetadataStore.setStatus(
                            this@ScreenAnalyzerService,
                            "تمت مزامنة توقيت UTC من الساعة الظاهرة في Quotex."
                        )
                    }
                    val parsed = MarketScreenMetadataDetector.parse(recognized.text)
                    val pairToApply = parsed.uniquePair?.let { detected ->
                        if (pairCandidate == detected) pairCandidateHits++ else {
                            pairCandidate = detected
                            pairCandidateHits = 1
                        }
                        if (pairCandidateHits >= 2 &&
                            detected != PaperSignalJournal.activePair(this@ScreenAnalyzerService)
                        ) detected else null
                    } ?: run {
                        if (parsed.ambiguousPair) {
                            pairCandidate = ""
                            pairCandidateHits = 0
                            MarketScreenMetadataStore.setStatus(
                                this@ScreenAnalyzerService,
                                "عُثر على عدة أزواج في الشاشة؛ لم أغيّر الزوج تلقائياً."
                            )
                        } else if (parsed.pairCandidates.isEmpty()) {
                            pairCandidate = ""
                            pairCandidateHits = 0
                        }
                        null
                    }
                    val timeframeToApply = parsed.uniqueTimeframe?.let { detected ->
                        if (timeframeCandidate == detected) timeframeCandidateHits++ else {
                            timeframeCandidate = detected
                            timeframeCandidateHits = 1
                        }
                        if (timeframeCandidateHits >= 2 &&
                            detected != MarketScreenMetadataStore.timeframe(this@ScreenAnalyzerService)
                        ) detected else null
                    } ?: run {
                        if (parsed.ambiguousTimeframe) {
                            timeframeCandidate = ""
                            timeframeCandidateHits = 0
                            MarketScreenMetadataStore.setStatus(
                                this@ScreenAnalyzerService,
                                "عُثر على عدة إطارات زمنية في الشاشة؛ لم أغيّر الإطار تلقائياً."
                            )
                        } else if (parsed.timeframeCandidates.isEmpty()) {
                            timeframeCandidate = ""
                            timeframeCandidateHits = 0
                        }
                        null
                    }

                    if (pairToApply != null || timeframeToApply != null) {
                        workerHandler?.post {
                            try {
                                if (pairToApply != null) {
                                    val old = PaperSignalJournal.activePair(this@ScreenAnalyzerService)
                                    val saved = PaperSignalJournal.setActivePair(this@ScreenAnalyzerService, pairToApply)
                                    if (saved != old) resetPredictionForMarketChange("تغيّر الزوج المكتشف من " + old + " إلى " + saved)
                                }
                                if (timeframeToApply != null) {
                                    MarketScreenMetadataStore.setTimeframe(this@ScreenAnalyzerService, timeframeToApply)
                                    resetPredictionForMarketChange("تغيّر إطار الرسم المكتشف إلى " + timeframeToApply)
                                }
                                val pairNow = PaperSignalJournal.activePair(this@ScreenAnalyzerService)
                                val timeframeNow = MarketScreenMetadataStore.timeframe(this@ScreenAnalyzerService)
                                MarketScreenMetadataStore.setStatus(
                                    this@ScreenAnalyzerService,
                                    "تم تأكيد الزوج " + pairNow + " والإطار " + timeframeNow + " بعد قراءتين مستقلتين."
                                )
                            } catch (error: Exception) {
                                MarketScreenMetadataStore.setStatus(
                                    this@ScreenAnalyzerService,
                                    error.message ?: "تعذر حفظ الزوج أو الإطار المكتشف."
                                )
                            }
                        }
                    } else if (parsed.uniquePair != null || parsed.uniqueTimeframe != null) {
                        MarketScreenMetadataStore.setStatus(
                            this@ScreenAnalyzerService,
                            "تُراجع قراءة الزوج والإطار؛ يلزم تطابق قراءتين قبل تغيير الإعدادات."
                        )
                    }
                }
                .addOnFailureListener(executor) { error ->
                    MarketScreenMetadataStore.setStatus(
                        this@ScreenAnalyzerService,
                        "تعذرت قراءة معلومات الرسم: " + (error.message ?: "خطأ OCR")
                    )
                }
                .addOnCompleteListener(executor) {
                    if (!inputBitmap.isRecycled) inputBitmap.recycle()
                    metadataScanInFlight = false
                }
        } catch (error: Exception) {
            if (!inputBitmap.isRecycled) inputBitmap.recycle()
            metadataScanInFlight = false
            MarketScreenMetadataStore.setStatus(
                this,
                "تعذر بدء التعرف النصي: " + (error.message ?: "خطأ OCR")
            )
        }
    }

    /**
     * Seeds visible closed M1 bars once, then appends only the newest closed
     * candle at each minute boundary. Missing minutes are never fabricated:
     * the strategy's contiguous-history check will restart its warm-up.
     */
    private fun updateM1History(
        closedCandles: List<VisualCandle>,
        nowMillis: Long,
        pair: String,
        frameIsFresh: Boolean
    ): List<ScreenM1Candle> {
        if (m1HistoryPair != pair) {
            screenM1History.clear()
            m1HistoryPair = pair
            lastArchivedScreenMinuteKey = ""
        }

        val minuteStart = Math.floorDiv(nowMillis, 60_000L) * 60_000L
        val intervalKey = pair + "|" + Math.floorDiv(nowMillis, 60_000L)
        val validClosed = closedCandles.filter {
            it.open.isFinite() && it.high.isFinite() && it.low.isFinite() && it.close.isFinite() &&
                it.high > it.low && it.high >= maxOf(it.open, it.close) && it.low <= minOf(it.open, it.close)
        }.sortedBy { it.x }

        if (screenM1History.isEmpty()) {
            val seed = validClosed.takeLast(FiveMinuteTrendEntryEngine.MAX_HISTORY_CANDLES)
            val newestOpenTime = minuteStart - 60_000L
            val firstOpenTime = newestOpenTime - (seed.size - 1L) * 60_000L
            seed.forEachIndexed { index, candle ->
                screenM1History.add(
                    ScreenM1Candle(
                        timestampMillis = firstOpenTime + index * 60_000L,
                        open = candle.open,
                        high = candle.high,
                        low = candle.low,
                        close = candle.close
                    )
                )
            }
            if (seed.isNotEmpty()) lastArchivedScreenMinuteKey = intervalKey
        } else if (frameIsFresh && intervalKey != lastArchivedScreenMinuteKey) {
            val newest = validClosed.lastOrNull()
            val timestamp = minuteStart - 60_000L
            val previous = screenM1History.lastOrNull()
            if (newest != null && previous != null && timestamp > previous.timestampMillis) {
                val duplicate = kotlin.math.abs(newest.open - previous.open) < 1e-4 &&
                    kotlin.math.abs(newest.high - previous.high) < 1e-4 &&
                    kotlin.math.abs(newest.low - previous.low) < 1e-4 &&
                    kotlin.math.abs(newest.close - previous.close) < 1e-4
                if (!duplicate) {
                    screenM1History.add(
                        ScreenM1Candle(timestamp, newest.open, newest.high, newest.low, newest.close)
                    )
                }
                lastArchivedScreenMinuteKey = intervalKey
            }
        }

        while (screenM1History.size > FiveMinuteTrendEntryEngine.MAX_HISTORY_CANDLES) {
            screenM1History.removeAt(0)
        }
        return screenM1History.toList()
    }

    private fun resetPredictionForMarketChange(reason: String) {
        consensusGate.reset()
        minuteLatch.reset()
        screenM1History.clear()
        lastArchivedScreenMinuteKey = ""
        missedOpportunityMinutes = 0
        lastQualificationReason = "أُعيد بدء الانتقاء بسبب تغيير الزوج أو إطار الرسم."
        latchedDecision = IndicatorEngine.waitDecision(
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
                maxLines = 2
            }
            body.addView(detailsText)

            reasonText = TextView(this).apply {
                textSize = 10f
                setTextColor(android.graphics.Color.rgb(255, 202, 120))
                maxLines = 2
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
            "اتجاه M5: " + decision.overallTrend + " • سجل M1: " + decision.closedCandles +
                "\nالزوج: " + pair + " • " + entryLabel

        reasonText?.text = when {
            !clockSynced ->
                "بانتظار قراءتين متطابقتين لساعة UTC؛ لا تدخل الآن."
            MarketScreenMetadataStore.timeframe(this) != "M1" ->
                "اختر إطار M1 في Quotex؛ اتجاه M5 يُحسب من السجل الداخلي."
            decision.closedCandles < FiveMinuteTrendEntryEngine.MIN_M1_CANDLES ->
                "يلزم سجل M1 كافٍ لبناء 50 شمعة M5."
            hasSignal ->
                "دقيقة الدخول " + entryClock + " UTC • انتهاء دقيقة " + expiryClock + " UTC."
            else ->
                "لا توجد إشارة مكتملة من استراتيجية M5/M1 الوحيدة. لا تدخل الآن."
        } + " • العدّ: " + secondsToEntry + " ث"

        showOverlay()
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
