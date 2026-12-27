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
    private var lastBacktestSignature = ""
    private var cachedBacktest = HistoricalBacktestResult()
    private var cachedPairModelPair = ""
    private var cachedPairModel: PairModelSnapshot? = null
    private var lastPairModelRefreshAt = 0L
    private var lastArchivedScreenMinuteKey = ""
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

    // Search continuously, assess the next M1 candle 40–30 seconds before entry,
    // and skip the minute if the strict qualification gate is not satisfied.
    private val signalTimingGate = CandleCloseSignalGate()
    private val consensusGate = SignalConsensusGate(
        windowSize = 7,
        requiredMatches = 5,
        minimumScore = StrongSignalQualification.MIN_STRENGTH_SCORE
    )
    private val minuteClock = MonotonicMinuteClock()
    private val marketRegimeTracker = MarketRegimeTracker()
    private var activeIntervalId = Long.MIN_VALUE
    private val minuteLatch = MinuteSignalLatch()
    @Volatile private var latchedDecision: IndicatorDecision? = null
    @Volatile private var latchedTargetIntervalId: Long = Long.MIN_VALUE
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
        marketRegimeTracker.reset()
        activeIntervalId = signalTimingGate.intervalId(captureStartedAt)
        minuteLatch.reset()
        latchedTargetIntervalId = Long.MIN_VALUE
        captureLatencySamples.clear()
        lastCaptureLatencyMs = 0L
        maxCaptureLatencyMs = 0L
        missedOpportunityMinutes = 0
        lastQualificationReason = "جارٍ تحليل السوق؛ لن تصدر إشارة إلا بعد اجتياز جميع شروط الفرصة القوية."
        latchedDecision = IndicatorEngine.waitDecision(
            "يحلل التطبيق الشموع باستمرار؛ يختار فرصة الدخول في نافذة 40–30 ثانية قبل شمعة M1 التالية، ويتجاوز الدقائق الضعيفة.",
            0
        )
        lastFrameAt = 0L
        lastAnalyzedAt = 0L
        frameNumber = 0L
        analyzedFrameNumber = 0L
        lastVisualFingerprint = null
        unchangedVisualFrames = 0
        lastBacktestSignature = ""
        cachedBacktest = HistoricalBacktestResult()
        lastArchivedScreenMinuteKey = ""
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
            val now = minuteClock.now(elapsedNow)
            val wallNow = System.currentTimeMillis()
            val clockOffsetMillis = minuteClock.wallClockOffsetMillis(wallNow, elapsedNow)
            lastFrameAt = now
            frameNumber += 1
            if (now - lastAnalyzedAt < FRAME_INTERVAL_MS) return
            lastAnalyzedAt = now
            analyzedFrameNumber += 1

            val bitmap = imageToBitmap(image)
                ?: throw IllegalStateException("وصل إطار فارغ أو غير صالح من Android")
            try {
                val fingerprint = visualFingerprint(bitmap)
                if (lastVisualFingerprint == fingerprint) unchangedVisualFrames++
                else unchangedVisualFrames = 0
                lastVisualFingerprint = fingerprint
                maybeDetectScreenMetadata(bitmap, now)
                val activePair = PaperSignalJournal.activePair(this@ScreenAnalyzerService)
                if (cachedPairModelPair.isNotBlank() && activePair != cachedPairModelPair) {
                    resetPredictionForMarketChange("تم تغيير الزوج النشط إلى " + activePair)
                }
                val modelWeights = OnlineStrategyTrainer.weightsForPrediction(this@ScreenAnalyzerService, activePair)
                if (activePair != cachedPairModelPair || now - lastPairModelRefreshAt >= 20_000L) {
                    cachedPairModel = PairLearningRepository.approvedModel(this@ScreenAnalyzerService, activePair)
                    cachedPairModelPair = activePair
                    lastPairModelRefreshAt = now
                }
                val detectedVision = ChartVisionAnalyzer.analyze(
                    bitmap, modelWeights, activePair, cachedPairModel
                )
                val visionResult = if (unchangedVisualFrames >= 7) {
                    val frozen = IndicatorEngine.waitDecision(
                        "تكررت بصمة صورة الشاشة دون أي تغير لعدة إطارات؛ أوقفت التصويت لمنع استخدام رسم متجمّد أو صورة قديمة.",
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
                val activeTimeframe = MarketScreenMetadataStore.timeframe(this@ScreenAnalyzerService)
                val rawAnalysis = if (activeTimeframe == "M1") {
                    visionResult
                } else {
                    val blocked = IndicatorEngine.waitDecision(
                        "تم التعرف على الإطار " + activeTimeframe + "؛ محرك الإشارة الحالي مضبوط على M1 فقط، لذلك أوقفت تثبيت إشارات الدقيقة الواحدة.",
                        visionResult.closedCandles.size
                    )
                    visionResult.copy(decision = blocked, preCloseDecision = blocked)
                }
                if (activeTimeframe == "M1") {
                    val latestClosed = rawAnalysis.closedCandles.lastOrNull()
                    if (latestClosed != null) {
                        // This minute boundary is estimated from Android's clock.
                        // Values remain SCREEN_RELATIVE and are not used as broker prices.
                        val estimatedOpenTime = Math.floorDiv(now, 60_000L) * 60_000L - 60_000L
                        val archiveKey = activePair + "|" + estimatedOpenTime
                        if (archiveKey != lastArchivedScreenMinuteKey) {
                            runCatching {
                                PairLearningRepository.recordScreenClosedCandle(
                                    this@ScreenAnalyzerService,
                                    activePair,
                                    "M1",
                                    estimatedOpenTime,
                                    latestClosed
                                )
                            }
                            lastArchivedScreenMinuteKey = archiveKey
                        }
                    }
                } else {
                    lastArchivedScreenMinuteKey = ""
                }
                val regimeTransition = if (rawAnalysis.closedCandles.size >= 24) {
                    marketRegimeTracker.observe(rawAnalysis.decision.marketRegime)
                } else {
                    null
                }
                val backtestSignature = rawAnalysis.closedCandles.takeLast(180).joinToString(";") {
                    String.format(Locale.US, "%.2f,%.2f,%.2f,%.2f", it.open, it.high, it.low, it.close)
                }
                if (backtestSignature != lastBacktestSignature) {
                    cachedBacktest = HistoricalBacktester.evaluate(rawAnalysis.closedCandles)
                    lastBacktestSignature = backtestSignature
                }
                val holdoutResult = cachedBacktest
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
                        latchedTargetIntervalId = intervalId
                        lastQualificationReason = "تم العثور على فرصة اجتازت شروط الانتقاء قبل افتتاح هذه الدقيقة."
                        latchedDecision = preparedForThisMinute
                    } else {
                        latchedTargetIntervalId = Long.MIN_VALUE
                        missedOpportunityMinutes += 1
                        latchedDecision = IndicatorEngine.waitDecision(
                            "لم تظهر فرصة قوية في النافذة السابقة؛ تم تجاوز هذه الدقيقة. يستمر البحث دون إصدار إشارة ضعيفة.",
                            0
                        )
                    }
                }

                // The analyzer continues on every frame, but only exceptionally
                // strong candidates may enter the 40–30 second pre-entry window.
                // A failed minute is skipped; there is deliberately no weak fallback.
                val inSignalWindow = signalTimingGate.isInPublishWindow(now)
                val liveCandidate = if (inSignalWindow) {
                    rawAnalysis.preCloseDecision ?: rawAnalysis.decision
                } else rawAnalysis.decision
                var publishSignalNow = false
                val hasDirection = liveCandidate.signal == "UP" || liveCandidate.signal == "DOWN"
                val nextIntervalId = intervalId + 1L
                var currentAssessment: StrongSignalAssessment? = null

                if (inSignalWindow && !minuteLatch.isLockedFor(nextIntervalId)) {
                    val hasEnoughCandles =
                        rawAnalysis.closedCandles.size >= StrongSignalQualification.MIN_CLOSED_CANDLES
                    val pairIsKnown = MarketScreenMetadataDetector.isSupportedPair(activePair)
                    val twoMinuteAssessment = TwoMinuteTrendConfirmation.evaluate(rawAnalysis.closedCandles)
                    currentAssessment = if (pairIsKnown && hasEnoughCandles && hasDirection &&
                        diagnostics.visualFreezeFrames < 7) {
                        StrongSignalQualification.evaluate(
                            liveCandidate,
                            diagnostics,
                            rawAnalysis.closedCandles.size,
                            MarketStructure.evaluate(rawAnalysis.closedCandles),
                            twoMinuteAssessment
                        )
                    } else null

                    val qualified = currentAssessment?.accepted == true
                    val consensusInput = if (qualified) {
                        liveCandidate.copy(
                            reason = liveCandidate.reason +
                                " • اجتاز فحص الانتقاء القوي: " +
                                currentAssessment!!.summary()
                        )
                    } else {
                        val rejection = currentAssessment?.summary()
                            ?: when {
                                !pairIsKnown ->
                                    "زوج التداول غير محدد أو غير صالح؛ لن أصدر إشارة قبل التعرف على الزوج أو تحديده."
                                diagnostics.visualFreezeFrames >= 7 ->
                                    "تدفق صورة الشاشة متجمّد؛ تم استبعاد هذا الإطار."
                                !hasEnoughCandles ->
                                    "يلزم " + StrongSignalQualification.MIN_CLOSED_CANDLES +
                                        " شمعة مغلقة على الأقل؛ المتوفر " +
                                        rawAnalysis.closedCandles.size + "."
                                !hasDirection ->
                                    liveCandidate.reason
                                else -> "البيانات الحالية لا تجتاز شروط جودة الإطار."
                            }
                        liveCandidate.copy(
                            signal = "SCAN",
                            strengthScore = 0,
                            reason = "لم تجتز القراءة شروط الانتقاء القوي: " + rejection
                        )
                    }
                    if (qualified) {
                        lastQualificationReason = currentAssessment!!.summary()
                    } else {
                        lastQualificationReason = consensusInput.reason
                    }
                    val confirmedCandidate = consensusGate.observe(consensusInput)

                    if (signalTimingGate.isFinalizationTime(now)) {
                        val finalCandidate = confirmedCandidate?.takeIf { qualified }
                        if (finalCandidate != null &&
                            finalCandidate.strengthScore >= StrongSignalQualification.MIN_STRENGTH_SCORE) {
                            val locked = finalCandidate.copy(
                                reason = finalCandidate.reason +
                                    " • إشارة انتقائية مؤكدة بالاتفاق المتكرر 5/7، ثُبّتت قبل دخول شمعة M1 بنحو 30 ثانية. " +
                                    "هذه إشارة تحليلية وليست ضماناً للنتيجة."
                            )
                            if (minuteLatch.lock(nextIntervalId, locked)) {
                                latchedDecision = locked
                                latchedTargetIntervalId = nextIntervalId
                                publishSignalNow = true
                                consensusGate.reset()
                            }
                        } else {
                            lastQualificationReason =
                                "لم يكتمل اتفاق 5 من 7 قراءات قوية في موعد القفل. " +
                                    (currentAssessment?.summary() ?: "استمر انتظار فرصة مؤهلة.")
                        }
                    }
                } else if (signalTimingGate.isDeadlineMissed(now) &&
                    !minuteLatch.isLockedFor(nextIntervalId)) {
                    // The lock deadline is over. Never emit an entry signal late.
                    consensusGate.reset()
                }

                val stableDecision = latchedDecision ?: IndicatorEngine.waitDecision(
                    "بانتظار اكتمال قراءات كافية لتثبيت أول إشارة.",
                    0
                )
                // Regime annotations update independently of direction: they never
                // mutate the latched UP/DOWN signal or its target-minute identity.
                val displayDecision = regimeTransition?.let { transition ->
                    stableDecision.copy(
                        marketRegime = transition.displayLabel + " · تغيرات الجلسة: " + transition.changeCount,
                        reason = if (transition.changed) {
                            stableDecision.reason + " • رُصد انتقال حالة السوق من " +
                                (transition.previous ?: "غير محدد") + " إلى " + transition.current +
                                "؛ لم يتغير اتجاه الدقيقة المقفلة."
                        } else stableDecision.reason
                    )
                } ?: stableDecision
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

                val status = when {
                    diagnostics.visualFreezeFrames >= 7 ->
                        "تحذير: لم تتغير بصمة الشاشة خلال " + diagnostics.visualFreezeFrames +
                            " إطارات متتالية؛ أُوقف التصويت حتى يتجدد الرسم."
                    analysis.detectedCandles == 0 ->
                        "الإطار وصل؛ لم أتعرف على شموع. بكسلات اللون: " + diagnostics.colorPixels +
                            "، مجموعات مرشحة: " + diagnostics.candidateGroups
                    analysis.detectedCandles <= StrategyEngine.MIN_CANDLES ->
                        "اكتُشفت " + analysis.detectedCandles + " شمعة مرئية؛ يلزم " +
                            (StrategyEngine.MIN_CANDLES + 1) + " شموع على الأقل (2 مغلقتان وواحدة جارية)"
                    publishSignalNow ->
                        "عُثر على فرصة قوية؛ ثُبّتت الإشارة قبل دخول شمعة M1 التالية بنحو 30 ثانية."
                    inSignalWindow && !minuteLatch.isLockedFor(intervalId + 1L) ->
                        "نافذة انتقاء الفرصة مفتوحة: 40–30 ثانية قبل الدخول. لا إشارة إلا بعد اجتياز الشروط كلها؛ " +
                            lastQualificationReason
                    signalTimingGate.isDeadlineMissed(now) &&
                        !minuteLatch.isLockedFor(intervalId + 1L) ->
                        "لم تتأهل هذه الدقيقة؛ تم تجاوزها ويستمر التحليل. دقائق الانتظار: " +
                            missedOpportunityMinutes + ". " + lastQualificationReason
                    stableDecision.signal == "UP" || stableDecision.signal == "DOWN" ->
                        "الإشارة الانتقائية مقفلة لشمعة الدخول الحالية؛ يتواصل التحليل للفرصة التالية."
                    else ->
                        "بحث انتقائي مستمر عن فرصة قوية؛ تم تجاوز " + missedOpportunityMinutes +
                            " دقيقة غير مؤهلة. " + lastQualificationReason
                }
                VisionStateStore.write(
                    this@ScreenAnalyzerService,
                    true,
                    status,
                    analysis.detectedCandles,
                    displayDecision,
                    diagnostics,
                    holdoutResult,
                    OnlineStrategyTrainer.read(this@ScreenAnalyzerService, activePair),
                    if (minuteClock.hasWallClockChanged()) {
                        "تحذير: ساعة Android تغيّرت عن مرجع بدء الجلسة؛ الانحراف " + clockOffsetMillis + " ms. لم يتم قياس فرق ساعة خادم Quotex."
                    } else {
                        "ساعة Android مستقرة ضمن حد الفحص؛ انحرافها عن مرجع بدء الجلسة " + clockOffsetMillis + " ms. ساعة خادم Quotex غير متاحة."
                    },
                    CaptureLatencyStats(
                        lastMs = lastCaptureLatencyMs,
                        averageMs = if (captureLatencySamples.isEmpty()) 0L else captureLatencySamples.average().toLong(),
                        maxMs = maxCaptureLatencyMs,
                        samples = captureLatencySamples.size
                    ),
                    clockOffsetMillis
                )
                val untilBoundary = signalTimingGate.remainingMillis(now)
                val displayTargetIntervalId = latchedTargetIntervalId
                mainHandler.post {
                    updateOverlay(analysis, untilBoundary, activePair, intervalId, displayTargetIntervalId)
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

    private fun resetPredictionForMarketChange(reason: String) {
        consensusGate.reset()
        minuteLatch.reset()
        latchedTargetIntervalId = Long.MIN_VALUE
        missedOpportunityMinutes = 0
        lastQualificationReason = "أُعيد بدء الانتقاء بسبب تغيير الزوج أو إطار الرسم."
        latchedDecision = IndicatorEngine.waitDecision(
            reason + "؛ تم إلغاء الإشارة السابقة حتى لا تنتقل بين أزواج أو أطر مختلفة.",
            0
        )
        cachedPairModel = null
        cachedPairModelPair = ""
        lastPairModelRefreshAt = 0L
        marketRegimeTracker.reset()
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
                textSize = 9f
                setTextColor(android.graphics.Color.rgb(255, 202, 120))
                maxLines = 9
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
        currentIntervalId: Long,
        targetIntervalId: Long
    ) {
        val decision = analysis.decision
        val quality = SignalQualityDiagnostics.evaluate(decision, analysis.diagnostics)
        val hasDirection = decision.signal == "UP" || decision.signal == "DOWN"
        val targetIsUpcoming = targetIntervalId == currentIntervalId + 1L
        val targetAlreadyStarted = targetIntervalId == currentIntervalId
        val entryMinute = if (targetIntervalId != Long.MIN_VALUE) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(targetIntervalId * 60_000L))
        } else "—"
        signalText?.text = when {
            hasDirection && targetIsUpcoming -> decision.signal + "  ·  دخول " + entryMinute
            hasDirection && targetAlreadyStarted -> decision.signal + "  ·  بدأت شمعة الهدف"
            else -> "SCAN  ·  لا دخول مثبت"
        }
        signalText?.setTextColor(
            when {
                hasDirection && targetIsUpcoming && decision.signal == "UP" ->
                    android.graphics.Color.rgb(65, 220, 145)
                hasDirection && targetIsUpcoming && decision.signal == "DOWN" ->
                    android.graphics.Color.rgb(255, 100, 110)
                else -> android.graphics.Color.rgb(255, 200, 105)
            }
        )
        val diag = analysis.diagnostics
        val frameTime = if (diag.lastFrameAt > 0L) {
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(diag.lastFrameAt))
        } else "—"
        val macdLine = decision.macdLine?.let { String.format(Locale.US, "%.3f", it) } ?: "—"
        val macdSignal = decision.macdSignal?.let { String.format(Locale.US, "%.3f", it) } ?: "—"
        val histogram = decision.macdHistogram?.let { String.format(Locale.US, "%.3f", it) } ?: "—"
        val twoMinuteSummary = TwoMinuteTrendConfirmation.evaluate(analysis.closedCandles).summary
        val entryStatus = when {
            targetIsUpcoming ->
                "دقيقة الدخول المستهدفة: $entryMinute عند افتتاح الشمعة التالية؛ القرار ثُبّت مسبقاً."
            targetAlreadyStarted ->
                "شمعة الهدف $entryMinute بدأت بالفعل؛ لا تدخل متأخراً، وانتظر إشارة جديدة."
            else ->
                "لا توجد دقيقة دخول مثبتة حالياً؛ لا تدخل اعتماداً على اتجاه السوق وحده."
        }
        detailsText?.text = "شموع مرصودة " + analysis.detectedCandles + " (" + decision.closedCandles + " مستخدمة) • RSI " +
            (decision.rsi?.let { String.format(Locale.US, "%.1f", it) } ?: "—") +
            "\nالاتجاه اللحظي: " + decision.instantTrend + " • الاتجاه العام: " + decision.overallTrend +
            "\nتحليل آخر دقيقتين (آخر شمعتين M1): " + twoMinuteSummary +
            "\nMACD " + macdLine + " • Signal " + macdSignal + " • Hist " + histogram +
            "\nFrames RX " + diag.frameNumber + " / Analyzed " + diag.analyzedFrameNumber + " • " + frameTime +
            "\nالزوج: " + pair + " • الإطار: " + MarketScreenMetadataStore.timeframe(this) +
            " • المتبقي لافتتاح الدقيقة التالية: " +
            String.format(Locale.US, "%02d:%02d", untilBoundaryMillis / 60_000L, (untilBoundaryMillis / 1_000L) % 60L) +
            " • نافذة القرار 00:40–00:30" +
            "\n" + entryStatus +
            "\nالتعرف التلقائي: " + MarketScreenMetadataStore.status(this)
        reasonText?.text = decision.reason +
            "\nقوة الاتجاه: " + decision.strengthScore + "/100" +
            " • اتفاق مصادر التحليل: " + quality.agreementPercent + "% (" + quality.directionVotes + "/" + quality.availableVotes + ")" +
            " • موثوقية بيانات الإشارة: " + quality.reliabilityPercent + "/100" +
            "\nمؤشر مخاطر الاستخراج: " + quality.visionRiskPercent + "/100 (ليس خطأً مرجعياً مقاساً)." +
            "\nأسباب الترجيح: " + quality.reasons.joinToString("؛ ") +
            "\nحالة الإطار: " + diag.visualFreezeFrames + " إطارات متطابقة متتابعة؛ الشموع المرفوضة هندسياً: " + diag.rejectedCandles +
            "\nانتقاء الفرصة: يتجاوز التطبيق الدقائق غير المؤهلة (حتى لو استغرق الانتظار 3 أو 5 أو 10 دقائق) ولا يصدر إشارة إلا عند تحقق الشروط." +
            "\nدقائق الانتظار: " + missedOpportunityMinutes + " • آخر فحص: " + lastQualificationReason +
            "\nيُقفل القرار قبل الدخول بنحو 30 ثانية وفق ساعة الهاتف الرتيبة؛ لا توجد مزامنة مؤكدة مع ساعة خادم Quotex." +
            "\nلا تدخل بعد افتتاح شمعة الهدف؛ وقت الجهاز ليس ساعة خادم Quotex."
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
        marketRegimeTracker.reset()
        minuteClock.reset()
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
        cachedPairModel = null
        cachedPairModelPair = ""
        lastPairModelRefreshAt = 0L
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
