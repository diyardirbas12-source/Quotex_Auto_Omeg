package com.diyar.lens;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class Monitor extends Service {
    static final String ACTION_LABEL="com.diyar.lens.LABEL_OUTCOME";
    static final String ACTION_STOP="com.diyar.lens.STOP_MONITOR";

    private static final String CHANNEL_MONITOR="lens_monitor";
    private static final String CHANNEL_ALERTS="lens_alerts_5s_v2";
    private static final String CHANNEL_LIVE_BIAS="lens_live_bias_v1";
    private static final int NOTIFICATION_ID=701;
    private static final int ALERT_ID=702;
    private static final int LIVE_BIAS_NOTIFICATION_ID=703;

    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread captureThread;
    private Handler captureHandler;
    private final Handler main=new Handler(Looper.getMainLooper());
    private Handler timerHandler;
    private WindowManager windowManager;
    private TextView overlay;
    private WindowManager.LayoutParams overlayParams;
    private LearningStore learningStore;
    private final CandleTracker candleTracker=new CandleTracker();
    private final AutoOutcomeVerifier autoOutcomeVerifier=new AutoOutcomeVerifier();
    private final ExecutorService automaticTrainingExecutor=Executors.newSingleThreadExecutor();
    private final AtomicBoolean automaticTrainingQueued=new AtomicBoolean(false);
    private long verifierPendingId=-1L;
    private volatile String latestAutoStatus="";
    private volatile int latestStableFrames=0;
    private long lastHistoryScan=0L;
    private volatile double latestFrameStability=0;
    private volatile double[] latestFeatures;
    private volatile String latestDetail="Waiting for first chart frame";
    private volatile String latestPrediction="No prediction yet";
    private volatile String latestLiveBias="WAIT";
    private volatile int latestLiveStrength=0;
    private volatile double latestLiveScore=0.0;
    private volatile String latestLastCandleDirection="WAIT";
    private final LiveBiasStabilizer liveBiasStabilizer=new LiveBiasStabilizer();
    private final LiveSignalGate liveSignalGate=new LiveSignalGate();
    private long lastFrameAt=0L;
    private volatile long lastGoodFrameAt=0L;
    private volatile double latestFrameQuality=0.0;
    private volatile int latestCandleCount=0;
    private volatile Rect overlayExclusionRect=new Rect();
    private long lastAlertBoundary=Long.MIN_VALUE;
    private int screenWidth,screenHeight,densityDpi;
    private int currentStartId;
    private boolean destroyed=false;

    private final Runnable timer=new Runnable() {
        @Override public void run() {
            if(destroyed) return;
            long nextDelay=200L;
            try {
                android.content.SharedPreferences prefs=getSharedPreferences("bounds",0);
                int seconds=prefs.getInt("interval",10);
                int offset=prefs.getInt("offset",0);
                long deviceNow=System.currentTimeMillis();
                long adjusted=deviceNow+offset;
                long frameAge=lastGoodFrameAt>0L?SystemClock.elapsedRealtime()-lastGoodFrameAt:Long.MAX_VALUE;
                if(frameAge>2000L) {
                    latestLiveBias="WAIT";
                    latestLiveStrength=0;
                    latestLiveScore=0.0;
                    latestLastCandleDirection="WAIT";
                    liveBiasStabilizer.reset();
                }
                long boundary=CycleClock.nextBoundary(deviceNow,seconds,offset);
                long remaining=boundary-adjusted;
                nextDelay=remaining<=6000L?50L:200L;

                if(boundary!=lastAlertBoundary && CycleClock.isPreAlertDue(adjusted,boundary,5000L)) {
                    lastAlertBoundary=boundary;
                    sendPreCycleAlert(boundary,seconds,adjusted);
                }

                String countdown=String.format(Locale.US,"Next %ds window in %02d.%d s",seconds,
                    Math.max(0,remaining/1000),Math.max(0,(remaining%1000)/100));
                android.content.SharedPreferences runtime=getSharedPreferences("lens_runtime",0);
                runtime.edit().putString("status","Screen capture active")
                    .putString("detail",latestDetail)
                    .putString("prediction",latestPrediction)
                    .putInt("detected_candles",latestCandleCount)
                    .putString("wait_reason",latestPrediction)
                    .putString("countdown",countdown).apply();
                updateOverlay(countdown);
            } catch(Exception e) {
                latestDetail="Timing monitor error: "+e.getClass().getSimpleName();
            }
            if(timerHandler!=null) timerHandler.postDelayed(this,nextDelay);
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        learningStore=new LearningStore(this);
        scheduleAutomaticTraining(learningStore.stats());
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        currentStartId=startId;
        if(intent!=null && ACTION_LABEL.equals(intent.getAction())) {
            boolean wasActive=projection!=null;
            recordOutcome(intent.getIntExtra("label",-1));
            if(!wasActive) stopSelf(startId);
            return START_NOT_STICKY;
        }
        if(intent!=null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if(intent==null || projection!=null) return START_NOT_STICKY;

        createChannels();
        startForeground(NOTIFICATION_ID,buildMonitorNotification("Chart analysis is starting"));
        try {
            MediaProjectionManager manager=(MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            Intent data;
            if(Build.VERSION.SDK_INT>=33) data=intent.getParcelableExtra("data",Intent.class);
            else data=intent.getParcelableExtra("data");
            if(data==null) throw new IllegalStateException("Missing screen-capture consent data");
            projection=manager.getMediaProjection(intent.getIntExtra("code",0),data);
            if(projection==null) throw new IllegalStateException("Screen capture was not created");

            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { stopSelf(); }
            },main);

            android.util.DisplayMetrics metrics=getResources().getDisplayMetrics();
            screenWidth=metrics.widthPixels;
            screenHeight=metrics.heightPixels;
            densityDpi=metrics.densityDpi;
            captureThread=new HandlerThread("QuotexLensCapture");
            captureThread.start();
            captureHandler=new Handler(captureThread.getLooper());
            reader=ImageReader.newInstance(screenWidth,screenHeight,PixelFormat.RGBA_8888,2);
            reader.setOnImageAvailableListener(this::analyzeFrame,captureHandler);
            display=projection.createVirtualDisplay("QuotexLensScreen",screenWidth,screenHeight,densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,captureHandler);
            if(display==null) throw new IllegalStateException("Unable to create screen capture surface");

            showOverlay();
            timerHandler=main;
            latestDetail="Waiting for chart pixels in the calibrated area";
            latestPrediction="No signal until enough candles and a trained model are available";
            timerHandler.post(timer);
            updateMonitorNotification("Screen analysis is active");
        } catch(Exception e) {
            latestDetail="Unable to start capture: "+e.getMessage();
            getSharedPreferences("lens_runtime",0).edit().putString("status","Capture failed")
                .putString("detail",latestDetail).apply();
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    private void analyzeFrame(ImageReader source) {
        Image image=null;
        try {
            image=source.acquireLatestImage();
            if(image==null) return;
            long now=SystemClock.elapsedRealtime();
            if(now-lastFrameAt<350L) return;
            lastFrameAt=now;

            android.content.SharedPreferences p=getSharedPreferences("bounds",0);
            // Safety migration for old installations if Main has not migrated settings yet.
            if(p.getInt("crop_profile_version",0)<3) {
                boolean portrait=image.getHeight()>=image.getWidth();
                p.edit().putInt("l",portrait?11:5).putInt("t",portrait?14:10)
                    .putInt("r",portrait?87:95).putInt("b",portrait?67:90)
                    .putInt("crop_profile_version",3).apply();
            }
            int l=p.getInt("l",11),t=p.getInt("t",14),r=p.getInt("r",87),b=p.getInt("b",67);
            int x0=image.getWidth()*l/100;
            int y0=image.getHeight()*t/100;
            int x1=image.getWidth()*r/100;
            int y1=image.getHeight()*b/100;
            CandleAnalyzer.Result result=CandleAnalyzer.analyze(image,x0,y0,x1,y1,overlayExclusionRect);
            latestFeatures=result.features;
            latestFrameQuality=result.quality;
            latestCandleCount=result.candles==null?0:result.candles.size();
            latestDetail=result.detail+" • detected candles "+latestCandleCount;
            if(result.features==null) {
                candleTracker.reset();
                autoOutcomeVerifier.reset(); verifierPendingId=-1L;
                latestStableFrames=0;
                latestFrameStability=0;
                latestFrameQuality=0;
                // Keep the real count even when fewer than four groups are detected.
                latestLiveBias="WAIT";
                latestLiveStrength=0;
                latestLiveScore=0.0;
                latestLastCandleDirection="WAIT";
                liveBiasStabilizer.reset();
                lastGoodFrameAt=0L;
                latestPrediction=describeCandleWait(latestCandleCount);
            } else {
                CandleTracker.Snapshot tracking=candleTracker.update(result.candles,image.getWidth());
                latestStableFrames=tracking.stableFrames;
                latestFrameStability=tracking.stability;
                LiveChartBias.Result rawLiveBias=LiveChartBias.analyze(
                    result.features,latestCandleCount,tracking.stableFrames,
                    tracking.stability,result.quality);
                LiveChartBias.Result liveBias=liveBiasStabilizer.update(rawLiveBias);
                latestLiveBias=liveBias.direction;
                latestLiveStrength=liveBias.strengthIndex;
                // Call on every stable frame: the gate deduplicates repeats and lets
                // a persistent opposite bias alert as soon as the cooldown expires.
                if("UP".equals(liveBias.direction) || "DOWN".equals(liveBias.direction)) {
                    notifyLiveBias(liveBias.direction,liveBias.strengthIndex);
                }
                latestLiveScore=liveBias.score;
                latestLastCandleDirection=result.candles!=null && !result.candles.isEmpty()
                    ? (result.candles.get(result.candles.size()-1).direction>0?"UP":"DOWN") : "WAIT";
                lastGoodFrameAt=now;
                // Weak visual labels only; exclude newest two groups.
                if(tracking.stableFrames>=3 && result.quality>=0.65 &&
                        (lastHistoryScan==0 || now-lastHistoryScan>=30000L)) {
                    lastHistoryScan=now;
                    int added=0;
                    for(VisualHistory.Example e:VisualHistory.extract(result.candles,y0,y1)) {
                        if(learningStore.addVisualHistory(e.features,e.label,p.getInt("interval",10))) added++;
                    }
                    if(added>0) latestAutoStatus=" • "+added+" historical visual samples stored separately";
                }
                String levels="";
                if(result.supportPercent>=0) levels+=" • S "+result.supportPercent+"%";
                if(result.resistancePercent>=0) levels+=" • R "+result.resistancePercent+"%";
                latestDetail=result.detail+levels+" • detected "+latestCandleCount+
                    " • frame match "+Math.round(tracking.stability*100)+"% ("+
                    tracking.stableFrames+" stable)"+latestAutoStatus;
                evaluateAutoOutcome(result,tracking,p,now);
                if(tracking.stableFrames<3) {
                    latestPrediction=localized("انتظار: نثبت مواضع الشموع عبر 3 إطارات متتالية.",
                        "WAIT: stabilizing candle positions across 3 consecutive frames.");
                } else if(latestCandleCount<6) {
                    latestPrediction=describeCandleWait(latestCandleCount);
                } else if(result.quality<0.65) {
                    latestPrediction=localized("انتظار: وضوح ألوان الشموع أو تطابق الإطارات غير كافٍ.",
                        "WAIT: candle colour clarity or frame consistency is insufficient.");
                } else {
                    CandleModel.Prediction prediction=CandleModel.predict(this,result.features,p.getInt("threshold",62));
                    if(!prediction.ready) {
                        if("NOT_VALIDATED".equals(prediction.label))
                            latestPrediction=localized("انتظار: النموذج لم يجتز اختبار التحقق المستقل؛ لن تصدر إشارة.",
                                "WAIT: the model did not pass independent validation; no signal.");
                        else
                            latestPrediction=localized("مرحلة جمع البيانات: "+prediction.samples+"/650 نتيجة مؤهلة؛ لا توجد إشارة بعد.",
                                "Learning phase: "+prediction.samples+"/650 eligible outcomes; no signal yet.");
                    } else {
                        int confidence=(int)Math.round(Math.max(prediction.pUp,1.0-prediction.pUp)*100.0);
                        if("UP".equals(prediction.label))
                            latestPrediction=localized("اتجاه النموذج: صعود UP • احتمال النموذج "+Math.round(prediction.pUp*100)+"% • ثقة "+confidence+"% • تجريبي.",
                                "Model bias: UP • P(up) "+Math.round(prediction.pUp*100)+"% • confidence "+confidence+"% • experimental.");
                        else if("DOWN".equals(prediction.label))
                            latestPrediction=localized("اتجاه النموذج: هبوط DOWN • احتمال الصعود "+Math.round(prediction.pUp*100)+"% • ثقة "+confidence+"% • تجريبي.",
                                "Model bias: DOWN • P(up) "+Math.round(prediction.pUp*100)+"% • confidence "+confidence+"% • experimental.");
                        else
                            latestPrediction=localized("انتظار: ثقة النموذج أقل من العتبة المطلوبة.",
                                "WAIT: model confidence is below the required threshold.");
                    }
                }
            }
        } catch(Exception e) {
            latestLiveBias="WAIT";
            latestPrediction=localized("انتظار: تعذّر تحليل إطار الشاشة الحالي. أعد إظهار الرسم.",
                "WAIT: could not analyse the current screen frame. Show the chart again.");
            latestLiveStrength=0;
            latestLiveScore=0.0;
            latestLastCandleDirection="WAIT";
            liveBiasStabilizer.reset();
            latestDetail="Frame analysis error: "+e.getClass().getSimpleName();
        } finally {
            if(image!=null) image.close();
        }
    }

    private String localized(String arabicText,String englishText) {
        return getSharedPreferences("lens_ui",0).getBoolean("arabic",true)?arabicText:englishText;
    }

    private String describeCandleWait(int count) {
        if(count<=0) return localized(
            "انتظار: لم تُكتشف شموع في مساحة الرسم. تأكد من ظهور الرسم وبدء مشاركة الشاشة.",
            "WAIT: no candles found in the chart area. Keep the chart visible and screen sharing active.");
        if(count<4) return localized(
            "انتظار: اكتُشفت "+count+" مجموعات فقط؛ يلزم 4 مجموعات واضحة على الأقل لبدء التحليل.",
            "WAIT: only "+count+" candle groups detected; at least 4 clear groups are needed to start analysis.");
        return localized(
            "انتظار: اكتُشفت "+count+" شموع؛ يلزم 6 شموع مستقرة قبل فحص أي إشارة.",
            "WAIT: "+count+" candles detected; 6 stable candles are required before checking a signal.");
    }

    private void sendPreCycleAlert(long boundary,int seconds,long adjustedNow) {
        double[] features=latestFeatures;
        android.content.SharedPreferences prefs=getSharedPreferences("bounds",0);
        boolean arabic=getSharedPreferences("lens_ui",0).getBoolean("arabic",true);
        String message;
        double pUp=0.5;
        long age=lastGoodFrameAt>0L?SystemClock.elapsedRealtime()-lastGoodFrameAt:Long.MAX_VALUE;
        String frameFailure=PreSignalGate.frameFailure(
            features!=null,age,latestStableFrames,latestFrameStability,
            latestFrameQuality,latestCandleCount);
        boolean stored=false;

        if(frameFailure!=null) {
            if("NO_CANDLES".equals(frameFailure))
                message=arabic?"انتظار: لم أعثر على شموع داخل مساحة الرسم المحددة. أبقِ الرسم ظاهرًا.":"WAIT: no candles found in the chart area. Keep the chart visible.";
            else if("TOO_FEW_CANDLES".equals(frameFailure))
                message=arabic?"انتظار: اكتُشفت "+latestCandleCount+" شموع فقط؛ يلزم 6 شموع واضحة قبل فحص الإشارة.":"WAIT: only "+latestCandleCount+" candles detected; 6 clear candles are required before checking a signal.";
            else if("STALE_FRAME".equals(frameFailure))
                message=arabic?"انتظار (WAIT): صورة الرسم قديمة؛ أبقِ Quotex ظاهرًا.":"WAIT: chart frame is stale; keep Quotex visible.";
            else if("UNSTABLE_TRACK".equals(frameFailure))
                message=arabic?"انتظار (WAIT): حركة الشموع غير مستقرة بعد.":"WAIT: candle tracking is not stable yet.";
            else if("LOW_QUALITY".equals(frameFailure))
                message=arabic?"انتظار (WAIT): وضوح الشموع أو تطابق الإطارات منخفض.":"WAIT: candle visibility or frame match is too low.";
            else
                message=arabic?"انتظار (WAIT): تعذر التحقق من الشموع الحالية.":"WAIT: current candles could not be verified.";
        } else {
            CandleModel.Prediction p=CandleModel.predict(this,features,prefs.getInt("threshold",62));
            PreSignalGate.Decision decision=PreSignalGate.decide(p.ready,p.label);
            pUp=p.pUp;
            if("UP".equals(decision.label)) {
                message=arabic
                    ? "صعود (UP) • قبل افتتاح شمعة الدقيقة التالية بنحو 5 ثوانٍ • احتمال النموذج "+Math.round(p.pUp*100)+"% • إشارة تجريبية."
                    : "UP • about 5 seconds before the next 1-minute candle • model P(up) "+Math.round(p.pUp*100)+"% • experimental.";
            } else if("DOWN".equals(decision.label)) {
                message=arabic
                    ? "هبوط (DOWN) • قبل افتتاح شمعة الدقيقة التالية بنحو 5 ثوانٍ • احتمال الصعود "+Math.round(p.pUp*100)+"% • إشارة تجريبية."
                    : "DOWN • about 5 seconds before the next 1-minute candle • model P(up) "+Math.round(p.pUp*100)+"% • experimental.";
            } else if("NOT_VALIDATED".equals(p.label)) {
                message=arabic
                    ? "انتظار (WAIT): النموذج لم يجتز الاختبار المستقل؛ لن أصدر اتجاهًا غير مؤهل."
                    : "WAIT: model did not pass independent validation; no unqualified direction is issued.";
            } else if("COLLECTING".equals(p.label)) {
                message=arabic
                    ? "انتظار (WAIT): بيانات التدريب المكتملة "+p.samples+"/650؛ لا توجد إشارة مؤهلة بعد."
                    : "WAIT: "+p.samples+"/650 completed training outcomes; no qualified signal yet.";
            } else {
                message=arabic
                    ? "انتظار (WAIT): ثقة النموذج أقل من العتبة المطلوبة."
                    : "WAIT: model confidence is below the required threshold.";
            }
            if("UP".equals(latestLiveBias) || "DOWN".equals(latestLiveBias)) {
                String liveName="UP".equals(latestLiveBias)
                    ? (arabic?"صعود UP":"UP") : (arabic?"هبوط DOWN":"DOWN");
                message += arabic
                    ? "\nالميل اللحظي للرسم: "+liveName+" • مؤشر بصري "+latestLiveStrength+"/100 • ليس توقعًا للشمعة التالية."
                    : "\nCurrent chart trend: "+liveName+" • visual index "+latestLiveStrength+"/100 • not a next-candle forecast.";
            }
            long cycleEnd=boundary+seconds*1000L;
            learningStore.addPending(features,pUp,p.ready &&
                ("UP".equals(decision.label)||"DOWN".equals(decision.label)),cycleEnd,seconds);
            learningStore.addLiveBiasSnapshot(cycleEnd,features,latestLastCandleDirection,
                latestLiveBias,latestLiveStrength,latestLiveScore,latestFrameQuality,
                latestFrameStability,latestCandleCount,seconds);
            stored=true;
        }

        latestPrediction=message;
        String alertTitle=arabic?"Quotex Lens • تنبيه قبل 5 ثوانٍ":"Quotex Lens • 5-second pre-alert";
        postAlert(alertTitle,message);
        updateOverlay("NEXT CANDLE • "+message);
        updateMonitorNotification("Next candle in about 5 seconds • "+message);
        getSharedPreferences("lens_runtime",0).edit()
            .putString("prediction",message)
            .putString("status",stored?"5-second live-chart alert sent":"5-second alert sent • WAIT")
            .putLong("last_pre_signal_boundary",boundary)
            .putLong("last_pre_signal_at",System.currentTimeMillis())
            .putString("detail",latestDetail)
            .apply();
    }

    private static final long AUTO_CLOSE_GRACE_MS=1800L;

    private void evaluateAutoOutcome(CandleAnalyzer.Result result,CandleTracker.Snapshot tracking,
                                     android.content.SharedPreferences prefs,long elapsedNow) {
        int seconds=prefs.getInt("interval",10);
        long adjustedNow=System.currentTimeMillis()+prefs.getInt("offset",0);
        LearningStore.Pending pending=learningStore.peekSingleEligible(adjustedNow-AUTO_CLOSE_GRACE_MS);
        if(pending==null) {
            autoOutcomeVerifier.reset();
            verifierPendingId=-1L;
            return;
        }
        if(verifierPendingId!=pending.id) {
            verifierPendingId=pending.id;
            autoOutcomeVerifier.reset();
        }

        // VisualHistory already excludes the two rightmost groups because they may be forming.
        // Use the second-rightmost group here for a more conservative closed-candle estimate.
        if(result.candles==null || result.candles.size()<5) {
            autoOutcomeVerifier.reset();
            return;
        }
        CandleAnalyzer.Candle candidate=result.candles.get(result.candles.size()-2);
        int label=autoOutcomeVerifier.observe(candidate.direction,candidate.x,
            tracking.stableFrames,tracking.stability,result.quality,elapsedNow,
            Math.max(8,screenWidth/80));
        if(label<0) return;

        if(learningStore.completeAutoOutcome(pending,label)) {
            learningStore.labelLiveBiasSnapshot(pending.cycleEnd,label,"visual_auto");
            LearningStore.Stats stats=learningStore.stats();
            latestAutoStatus=" • training pool "+stats.trainingTotal+"/650";
            // Automatically inferred labels are visual observations, not broker-verified OHLC.
            String state="Visual estimate "+(label==1?"UP":"DOWN")+
                " • training pool "+stats.trainingTotal+"/650"+
                " (auto "+stats.automatic+", manual "+stats.total+")";
            scheduleAutomaticTraining(stats);
            getSharedPreferences("lens_runtime",0).edit()
                .putString("auto_learning",state)
                .putString("status","Automatic visual outcome saved; retraining scheduled")
                .putString("detail",latestDetail+latestAutoStatus)
                .apply();
        }
        autoOutcomeVerifier.reset();
        verifierPendingId=-1L;
    }

    /** Retrains on-device from eligible auto+manual labels without blocking screen capture. */
    private void scheduleAutomaticTraining(LearningStore.Stats stats) {
        if(stats==null) return;
        int collected=stats.total+stats.automatic;
        long now=System.currentTimeMillis();
        android.content.SharedPreferences schedule=getSharedPreferences("lens_auto_training",0);
        int lastCollected=schedule.getInt("last_collected",0);
        long lastAttempt=schedule.getLong("last_attempt_at",0L);
        boolean due;
        if(collected<650) {
            due=collected-lastCollected>=10;
        } else {
            due=lastCollected<650 || collected-lastCollected>=10 ||
                (lastAttempt>0L && now>=lastAttempt && now-lastAttempt>=300000L);
        }
        if(!due || !automaticTrainingQueued.compareAndSet(false,true)) return;
        schedule.edit().putInt("last_collected",collected)
            .putLong("last_attempt_at",now).apply();
        getSharedPreferences("lens_runtime",0).edit()
            .putString("auto_training","Queued automatic model training…").apply();
        try {
            automaticTrainingExecutor.execute(() -> {
                try {
                    int trained=CandleModel.train(getApplicationContext());
                    android.content.SharedPreferences model=getSharedPreferences("lens_model",0);
                    LearningStore.Stats after=learningStore.stats();
                    String state;
                    if(trained<650) {
                        state="Training waiting for more outcomes: "+trained+"/650. Current balance UP "+
                            after.trainingUp+", DOWN "+after.trainingDown+".";
                    } else if(after.trainingUp<150 || after.trainingDown<150) {
                        state="Training paused: need at least 150 UP and 150 DOWN outcomes; current UP "+
                            after.trainingUp+", DOWN "+after.trainingDown+".";
                    } else if(model.getBoolean("validation_qualified",false)) {
                        state="Automatic training completed. Chronological holdout passed; experimental only.";
                    } else {
                        state="Training completed, but independent validation failed; next-candle output remains WAIT.";
                    }
                    getSharedPreferences("lens_runtime",0).edit()
                        .putString("auto_training",state).apply();
                } catch(RuntimeException e) {
                    getSharedPreferences("lens_runtime",0).edit()
                        .putString("auto_training","Automatic training error: "+e.getClass().getSimpleName()).apply();
                } finally {
                    automaticTrainingQueued.set(false);
                }
            });
        } catch(RuntimeException e) {
            automaticTrainingQueued.set(false);
        }
    }
    private void recordOutcome(int label) {
        if(label!=0 && label!=1) return;
        android.content.SharedPreferences prefs=getSharedPreferences("bounds",0);
        long adjustedNow=System.currentTimeMillis()+prefs.getInt("offset",0);
        LearningStore.Pending pending=learningStore.takeLatestEligible(adjustedNow);
        if(pending==null) {
            getSharedPreferences("lens_runtime",0).edit()
                .putString("status","No completed cycle awaiting a label")
                .putString("detail","Wait until a full monitored cycle has closed, then record its actual direction.").apply();
            postAlert("Outcome not recorded","No completed unlabelled cycle is ready yet.");
            return;
        }
        int seconds=prefs.getInt("interval",10);
        learningStore.add(pending.features,label,pending.predicted,pending.signal,seconds);
        learningStore.labelLiveBiasSnapshot(pending.cycleEnd,label,"manual");
        LearningStore.Stats stats=learningStore.stats();
        scheduleAutomaticTraining(stats);
        String state="Saved manually confirmed outcome "+(label==1?"UP":"DOWN")+
            " • "+stats.total+" manual • "+stats.automatic+" visual estimates";
        getSharedPreferences("lens_runtime",0).edit().putString("status","Training data updated")
            .putString("detail",state+" • hit rate "+(stats.predictions==0?"—":Math.round(stats.accuracy*100)+"%")+" • Brier "+(stats.predictions==0?"—":String.format(Locale.US,"%.3f",stats.brier)))
            .putString("prediction",localized("حُفظت النتيجة؛ سيعمل التدريب في الخلفية عند حلول موعده.",
                "Outcome saved; background training will run when due.")).apply();
        postAlert("Quotex Lens • outcome saved",state);
    }

    private void createChannels() {
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(nm==null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL_MONITOR,"Quotex Lens monitor",NotificationManager.IMPORTANCE_LOW));
        NotificationChannel alerts=new NotificationChannel(CHANNEL_ALERTS,
            "Quotex Lens • alerts 5 seconds before candle",NotificationManager.IMPORTANCE_HIGH);
        alerts.enableVibration(true);
        alerts.setVibrationPattern(new long[]{0,250,120,350});
        nm.createNotificationChannel(alerts);
        NotificationChannel live=new NotificationChannel(CHANNEL_LIVE_BIAS,
            "Quotex Lens • real-time chart direction",NotificationManager.IMPORTANCE_HIGH);
        live.setDescription("Alerts when a stable visible chart direction changes to UP or DOWN.");
        live.enableVibration(true);
        live.setVibrationPattern(new long[]{0,180,90,180});
        nm.createNotificationChannel(live);
    }

    private Notification buildMonitorNotification(String text) {
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,Monitor.class).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b=new Notification.Builder(this,CHANNEL_MONITOR)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Quotex Lens running")
            .setContentText(text)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,android.R.drawable.ic_media_pause),"Stop",stop).build());
        return b.build();
    }

    private void updateMonitorNotification(String text) {
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(nm!=null) nm.notify(NOTIFICATION_ID,buildMonitorNotification(text));
    }

    private void postAlert(String title,String message) {
        try {
            PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n=new Notification.Builder(this,CHANNEL_ALERTS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText(message).setStyle(new Notification.BigTextStyle().bigText(message))
                .setContentIntent(open).setCategory(Notification.CATEGORY_ALARM)
                .setAutoCancel(true).build();
            NotificationManager nm=getSystemService(NotificationManager.class);
            if(nm!=null) nm.notify(ALERT_ID,n);
        } catch(SecurityException ignored) {
            getSharedPreferences("lens_runtime",0).edit()
                .putString("detail","Notifications are disabled. Enable notification permission to receive pre-cycle alerts.").apply();
        }
    }
    /** Sends a separate notification for a newly confirmed live chart direction.
     * This reports the currently visible chart bias, never a next-candle forecast. */
    private void notifyLiveBias(String direction,int strength) {
        if(!liveSignalGate.shouldNotify(direction,SystemClock.elapsedRealtime())) return;
        boolean arabic=getSharedPreferences("lens_ui",0).getBoolean("arabic",true);
        String title=arabic?"Quotex Lens • اتجاه الرسم اللحظي":"Quotex Lens • Live chart direction";
        String message;
        if("UP".equals(direction)) {
            message=arabic
                ? "الميل المرئي الحالي: صعود (UP) • مؤشر بصري "+strength+"/100. هذا وصف لحركة الرسم الحالية، وليس توقعًا للشمعة القادمة."
                : "Current visible bias: UP • visual index "+strength+"/100. This describes the current chart, not the next candle.";
        } else {
            message=arabic
                ? "الميل المرئي الحالي: هبوط (DOWN) • مؤشر بصري "+strength+"/100. هذا وصف لحركة الرسم الحالية، وليس توقعًا للشمعة القادمة."
                : "Current visible bias: DOWN • visual index "+strength+"/100. This describes the current chart, not the next candle.";
        }
        try {
            PendingIntent open=PendingIntent.getActivity(this,3,new Intent(this,Main.class),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n=new Notification.Builder(this,CHANNEL_LIVE_BIAS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(message))
                .setContentIntent(open).setCategory(Notification.CATEGORY_STATUS)
                .setAutoCancel(true).build();
            NotificationManager nm=getSystemService(NotificationManager.class);
            if(nm!=null) nm.notify(LIVE_BIAS_NOTIFICATION_ID,n);
        } catch(SecurityException ignored) {
            getSharedPreferences("lens_runtime",0).edit()
                .putString("detail","Live notifications are disabled. Enable notification permission.").apply();
        }
    }


    private boolean overlayExpanded=false;
    private void showOverlay() {
        if(!Settings.canDrawOverlays(this)) {
            getSharedPreferences("lens_runtime",0).edit().putString("status","Capture active; overlay permission missing").apply();
            return;
        }
        windowManager=getSystemService(WindowManager.class);
        overlay=new TextView(this);
        overlay.setText("LENS • STARTING");
        overlay.setTextColor(Color.WHITE);
        overlay.setTextSize(12);
        overlay.setPadding(dp(10),dp(7),dp(10),dp(7));
        overlay.setBackgroundColor(Color.rgb(20,43,54));
        overlay.setElevation(dp(8));
        overlayParams=new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        overlayParams.gravity=Gravity.TOP|Gravity.START;
        overlayParams.x=dp(8); overlayParams.y=dp(5);
        overlay.setContentDescription("Quotex Lens: tap to expand, drag to move");
        overlay.setOnTouchListener(new ViewTouchMover());
        try { windowManager.addView(overlay,overlayParams); } catch(Exception e) {
            overlay=null;
            getSharedPreferences("lens_runtime",0).edit().putString("status","Overlay unavailable: "+e.getClass().getSimpleName()).apply();
        }
    }

    private final class ViewTouchMover implements android.view.View.OnTouchListener {
        private int startX,startY;
        private float touchX,touchY;
        private boolean moved;
        @Override public boolean onTouch(android.view.View view,MotionEvent event) {
            if(overlayParams==null || windowManager==null) return false;
            if(event.getAction()==MotionEvent.ACTION_DOWN) {
                startX=overlayParams.x; startY=overlayParams.y;
                touchX=event.getRawX(); touchY=event.getRawY(); moved=false; return true;
            }
            if(event.getAction()==MotionEvent.ACTION_MOVE) {
                int dx=(int)(event.getRawX()-touchX),dy=(int)(event.getRawY()-touchY);
                if(Math.abs(dx)+Math.abs(dy)>dp(6)) moved=true;
                if(!moved) return true;
                overlayParams.x=Math.max(0,Math.min(Math.max(0,screenWidth-view.getWidth()),startX+dx));
                overlayParams.y=Math.max(0,Math.min(Math.max(0,screenHeight-view.getHeight()),startY+dy));
                try { windowManager.updateViewLayout(overlay,overlayParams); } catch(Exception ignored) {}
                return true;
            }
            if(event.getAction()==MotionEvent.ACTION_UP) {
                if(!moved) { overlayExpanded=!overlayExpanded; view.performClick(); }
                return true;
            }
            return event.getAction()==MotionEvent.ACTION_CANCEL;
        }
    }

    private void updateOverlay(String countdown) {
        main.post(() -> {
            if(overlay==null) return;
            String state=latestPrediction;
            if(state.length()>100) state=state.substring(0,97)+"…";
            boolean arabic=getSharedPreferences("lens_ui",0).getBoolean("arabic",true);
            String archive=HistoricalOtcModel.overlayLabel(arabic);
            String lastValue="UP".equals(latestLastCandleDirection)?"UP":
                ("DOWN".equals(latestLastCandleDirection)?"DOWN":"WAIT");
            String trendValue="UP".equals(latestLiveBias)?"UP":
                ("DOWN".equals(latestLiveBias)?"DOWN":"WAIT");
            String lastLabel=arabic?"آخر شمعة مرئية: ":"LAST VISIBLE CANDLE: ";
            String trendLabel=arabic?"ميل الرسم الحديث (حتى 8 مجموعات): ":"RECENT CHART BIAS (up to 8 groups): ";
            String strength=arabic?"مؤشر بصري ":"Visual index ";
            String strengthValue=("UP".equals(latestLiveBias)||"DOWN".equals(latestLiveBias))
                ? latestLiveStrength+"/100" : "—";
            String detected=arabic?"الشموع المكتشفة: ":"CANDLES DETECTED: ";
            String next=overlayExpanded
                ? "QUOTEX LENS • LIVE\n"+lastLabel+lastValue+"\n"+trendLabel+trendValue
                    +" • "+strength+strengthValue+" • "+(arabic?"مقياس غير احتمالي":"not a probability")
                    +"\n"+detected+latestCandleCount+" • "+(arabic?"يلزم 6 للإشارة":"6 needed for a signal")
                    +"\nNEXT CANDLE MODEL: "+state+"\n"+archive+"\n"+countdown
                    +"\nTap to collapse • Drag to move"
                : "LENS • "+detected+latestCandleCount+" • LAST "+lastValue+" • TREND "+trendValue+
                    " • "+strength+strengthValue+" • "+countdown;
            getSharedPreferences("lens_runtime",0).edit()
                .putString("historical_prediction",archive)
                .putString("live_visual_bias",latestLiveBias)
                .putInt("live_visual_strength",latestLiveStrength)
                .putString("last_visible_candle",latestLastCandleDirection)
                .putString("next_candle_prediction",state)
                .apply();
            if(!next.contentEquals(overlay.getText())) overlay.setText(next);
            // Keep the floating card excluded even when the user drags it over the plot.
            overlay.post(() -> {
                if(overlay==null) return;
                int[] location=new int[2];
                overlay.getLocationOnScreen(location);
                overlayExclusionRect=new Rect(location[0],location[1],
                    location[0]+overlay.getWidth(),location[1]+overlay.getHeight());
            });
        });
    }

    private int dp(float value) {
        return (int)(value*getResources().getDisplayMetrics().density+0.5f);
    }

    @Override public void onDestroy() {
        destroyed=true;
        autoOutcomeVerifier.reset(); verifierPendingId=-1L;
        if(timerHandler!=null) timerHandler.removeCallbacks(timer);
        if(overlay!=null && windowManager!=null) {
            try { windowManager.removeView(overlay); } catch(Exception ignored) {}
            overlay=null;
        }
        overlayExclusionRect=new Rect();
        if(display!=null) { try { display.release(); } catch(Exception ignored) {} display=null; }
        if(reader!=null) { try { reader.setOnImageAvailableListener(null,null); reader.close(); } catch(Exception ignored) {} reader=null; }
        if(projection!=null) { try { projection.stop(); } catch(Exception ignored) {} projection=null; }
        if(captureThread!=null) { captureThread.quitSafely(); captureThread=null; }
        candleTracker.reset();
        liveBiasStabilizer.reset();
        latestLiveBias="WAIT";
        latestLiveStrength=0;
        latestLiveScore=0.0;
        latestLastCandleDirection="WAIT";
        latestStableFrames=0;
        latestFrameStability=0;
        latestFrameQuality=0;
        latestCandleCount=0;
        automaticTrainingExecutor.shutdownNow();
        if(learningStore!=null) { learningStore.close(); learningStore=null; }
        getSharedPreferences("lens_runtime",0).edit().putString("status","Monitor stopped")
            .putString("countdown","").apply();
        stopForeground(true);
        super.onDestroy();
    }
}
