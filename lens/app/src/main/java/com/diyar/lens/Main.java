package com.diyar.lens;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.Manifest;
import android.content.pm.PackageManager;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.time.LocalDate;
import java.time.ZoneOffset;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

public class Main extends Activity {
    private static final int CAPTURE=41, OVERLAY=42, NOTIFICATIONS=43, PICK_OHLC=44, SAVE_OTC_ZIP=45, PICK_OTC_ZIP=46, PICK_TRAINING=47, SAVE_LIVE_BIAS_CSV=48;
    private LinearLayout content;
    private EditText left,top,right,bottom,interval,offset,threshold,otcApiKeyInput,otcSymbolInput;
    private TextView status,scan,modelStats,researchStats;
    private final ExecutorService researchExecutor=Executors.newSingleThreadExecutor();
    private LearningStore learningStore;
    private boolean waitingForOverlay=false;
    private boolean notificationPromptHandled=false;
    private boolean arabic=true;
    private boolean otcSyncRunning=false;
    private final android.os.Handler ui=new android.os.Handler();
    private final Runnable refresh=new Runnable() {
        @Override public void run() { refreshStatus(); ui.postDelayed(this,1000); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(10,17,27));
        getWindow().setNavigationBarColor(Color.rgb(10,17,27));
        getWindow().getDecorView().setSystemUiVisibility(0);
        scheduleDailyOtcSync();
        learningStore=new LearningStore(this);
        arabic=getSharedPreferences("lens_ui",0).getBoolean("arabic",true);
        buildUi();
        loadSettings();
    }

    private String s(String ar,String en) { return arabic?ar:en; }

    private void buildUi() {
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(8,15,24));
        content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16),dp(18),dp(16),dp(24));
        scroll.addView(content);
        setContentView(scroll);
        LinearLayout hero=card();
        hero.addView(text("QUOTEX LENS AUTO",24,Color.WHITE,true));
        hero.addView(text(s("تحليل الشموع والتعلّم التلقائي","Automatic candle analysis and learning"),14,Color.rgb(77,211,190),true));
        hero.addView(text("VERSION 0.6.9  •  SMART CANDLE DETECTION + AUTO LEARNING",10,Color.rgb(135,154,174),false));
        content.addView(hero);
        // Keep internal settings fields for existing capture service; no manual controls.
        left=new EditText(this); top=new EditText(this); right=new EditText(this); bottom=new EditText(this);
        interval=new EditText(this); offset=new EditText(this); threshold=new EditText(this);
        left.setText("11"); top.setText("14"); right.setText("87"); bottom.setText("67");
        interval.setText("60"); offset.setText("0"); threshold.setText("62");
        otcSymbolInput=new EditText(this); otcSymbolInput.setText("EURUSD_otc");
        LinearLayout otc=card();
        otc.addView(section(s("بيانات شموع Quotex OTC الحقيقية","QUOTEX OTC CANDLE DATA"),
            s("اربط مصدر OTCFeed المستقل مرة واحدة. سيجمع التطبيق حتى خمسة أزواج يوميًا ويدرّب نموذجًا منفصلًا لكل زوج. بيانات الخطة المجانية متأخرة 15 دقيقة؛ لذلك يعرض UP أو DOWN فقط عند اجتياز الاختبار المستقل، وإلا يعرض انتظار.",
              "Connect the independent OTCFeed source once. It collects up to five pairs daily and trains each separately. Free data is delayed 15 minutes; UP or DOWN appears only after independent qualification, otherwise WAIT.")));
        TextView signup=text(s("إنشاء مفتاح مجاني من OTCFeed","Get a free OTCFeed key"),
            12,Color.rgb(77,211,190),true);
        signup.setOnClickListener(v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://otcfeed.com/signup"))); }
            catch(Exception e) { Toast.makeText(this,s("تعذر فتح صفحة المصدر","Unable to open provider page"),Toast.LENGTH_LONG).show(); }
        });
        otc.addView(signup);
        otcApiKeyInput=plainField(s("الصق مفتاح OTCFeed الذي يبدأ بـ otcf_","Paste your OTCFeed key (starts with otcf_)"),true);
        otc.addView(otcApiKeyInput);
        Button connect=button(s("حفظ المفتاح وجمع شموع OTC تلقائيًا","SAVE KEY & SYNC QUOTEX OTC"),true);
        connect.setOnClickListener(v -> connectOtcFeed());
        otc.addView(connect);
        researchStats=text(getSharedPreferences("otc_feed",0).getString("summary",
            s("لم يتم ربط مصدر OTC بعد. أدخل المفتاح المجاني مرة واحدة.","OTC data source is not connected. Enter the free key once.")),
            11,Color.rgb(184,198,212),false);
        researchStats.setLineSpacing(dp(3),1f);
        otc.addView(researchStats);
        content.addView(otc);
        LinearLayout actions=card();
        actions.addView(section(s("إشارة قبل افتتاح الشمعة بـ 5 ثوانٍ","5-SECOND PRE-CANDLE SIGNAL"),
            s("اضبط رسم Quotex على شموع دقيقة واحدة. عند طلب مشاركة الشاشة اختر «الشاشة بالكامل» وليس نافذة Lens فقط، ثم انتقل إلى Quotex واترك الرسم ظاهرًا. يعمل Lens في الخلفية ويراقب الشاشة ويرسل تنبيهًا قبل حد الدقيقة بنحو 5 ثوانٍ. لا تنتقل إلى تطبيق آخر أثناء التحليل.",
              "Set the Quotex chart to 1-minute candles. Start screen sharing here, then switch to Quotex and keep its chart visible. Lens runs in the foreground service while Quotex stays on screen and alerts about 5 seconds before the minute boundary. Do not switch to another app during analysis.")));
        Button start=button(s("بدء التحليل والتعلّم","START ANALYSIS"),true);
        start.setOnClickListener(v -> beginCapture());
        actions.addView(start);
        Button stop=button(s("إيقاف المراقبة","STOP"),false);
        stop.setOnClickListener(v -> { stopService(new Intent(this,Monitor.class)); status.setText(s("المراقبة متوقفة","Monitor stopped")); });
        actions.addView(stop);
        content.addView(actions);
        LinearLayout live=card();
        live.addView(section(s("اتجاه الرسم اللحظي","LIVE CHART DIRECTION"),s("تعرض النافذة آخر مجموعة شموع مكتشفة — وقد تكون قيد التكوين — منفصلة عن ميل حتى 8 مجموعات حديثة. لا يتبدل الميل إلا بعد ترشيح الإطارات وتأكيد ثلاث قراءات متتابعة. المؤشر مقياس بصري غير احتمالي، وليس توقعًا للشمعة التالية.","The overlay separates the last detected candle group—which may still be forming—from the bias across up to 8 recent groups. The bias changes only after frame filtering and three consecutive confirmations. The index is visual, not a probability or a next-candle forecast.")));
        status=text("",16,Color.WHITE,true);
        scan=text("",13,Color.rgb(171,184,199),false);
        live.addView(status); live.addView(scan);
        content.addView(live);
        LinearLayout learning=card();
        learning.addView(section(s("التعلّم والاختبار","LEARNING & TEST"),s("يحفظ التطبيق لقطة عند تنبيه ما قبل الشمعة، ثم يربطها بنتيجة الدورة عند توفرها. التسمية اليدوية منفصلة عن التقدير البصري الآلي؛ لا تُعامل التقديرات الآلية كحقيقة سوقية مؤكدة.","The app saves a snapshot at the pre-candle alert and links it to the later cycle outcome. Manual labels are kept separate from automatic visual estimates; automatic estimates are not verified market ground truth.")));
        modelStats=text("",12,Color.rgb(184,198,212),false);
        learning.addView(modelStats);
        Button exportLiveBias=button(s("تصدير سجل لقطات الشموع CSV","EXPORT PRE-CANDLE SNAPSHOTS CSV"),false);
        exportLiveBias.setOnClickListener(v -> pickSaveLiveBiasCsv());
        learning.addView(exportLiveBias);
        content.addView(learning);

        LinearLayout archive=card();
        archive.addView(section(
            s("التقدير التاريخي المدمج — ليس إشارة مباشرة","EMBEDDED HISTORICAL ESTIMATE — NOT LIVE"),
            s("هذا النموذج دُرّب على عينة Sandbox تاريخية مستقلة لزوج EURUSD_otc. سيظهر اتجاهه في النافذة العائمة أثناء تشغيل مراقبة الشاشة، مع إبقائه منفصلًا عن إشارة الشموع الحالية.",
              "This model was trained on an independent historical EURUSD_otc sandbox sample. Its direction is shown in the floating overlay while screen monitoring runs, separately from the current-chart signal.")));
        TextView archiveStats=text(HistoricalOtcModel.summary(arabic),12,Color.rgb(184,198,212),false);
        archiveStats.setLineSpacing(dp(3),1f);
        archive.addView(archiveStats);
        content.addView(archive);
    }

    private void loadSettings() {
        android.content.SharedPreferences p=getSharedPreferences("bounds",0);
        if(p.getInt("crop_profile_version",0)<3) {
            boolean portrait=getResources().getDisplayMetrics().heightPixels>=
                getResources().getDisplayMetrics().widthPixels;
            p.edit().putInt("l",portrait?11:5).putInt("t",portrait?14:10)
                .putInt("r",portrait?87:95).putInt("b",portrait?67:90)
                .putInt("crop_profile_version",3).apply();
        }
        left.setText(String.valueOf(p.getInt("l",11)));
        top.setText(String.valueOf(p.getInt("t",14)));
        right.setText(String.valueOf(p.getInt("r",87)));
        bottom.setText(String.valueOf(p.getInt("b",67)));
        interval.setText("60");
        offset.setText("0");
        p.edit().putInt("interval",60).putInt("offset",0).apply();
        threshold.setText(String.valueOf(p.getInt("threshold",62)));
        refreshStatus();
        syncOtcIfDue();
    }

    private boolean saveSettings(boolean showMessage) {
        try {
            int l=num(left),t=num(top),r=num(right),b=num(bottom);
            int seconds=num(interval),off=num(offset),conf=num(threshold);
            if(l<0||t<0||r>100||b>100||l>=r||t>=b)
                throw new IllegalArgumentException(s("حدود الرسم يجب أن تكون مرتبة بين 0 و100.","Chart bounds must be ordered from 0 to 100."));
            if(seconds<5||seconds>300)
                throw new IllegalArgumentException(s("الدورة يجب أن تكون بين 5 و300 ثانية.","Cycle must be between 5 and 300 seconds."));
            if(off< -120000 || off>120000)
                throw new IllegalArgumentException(s("فرق الساعة يجب أن يكون ضمن ±120000 ms.","Clock offset must be within ±120000 ms."));
            if(conf<55||conf>90)
                throw new IllegalArgumentException(s("عتبة الثقة يجب أن تكون بين 55% و90%.","Confidence threshold must be 55–90%."));
            getSharedPreferences("bounds",0).edit().putInt("l",l).putInt("t",t).putInt("r",r).putInt("b",b)
                .putInt("interval",seconds).putInt("offset",off).putInt("threshold",conf).apply();
            hideKeyboard();
            if(showMessage) Toast.makeText(this,s("تم حفظ المعايرة","Calibration saved"),Toast.LENGTH_SHORT).show();
            return true;
        } catch(Exception e) {
            Toast.makeText(this,e.getMessage()==null?s("إعدادات غير صالحة","Invalid settings"):e.getMessage(),Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void syncClockAtBoundary() {
        try {
            int seconds=num(interval);
            int suggested=CycleClock.offsetForObservedBoundary(System.currentTimeMillis(),seconds);
            offset.setText(String.valueOf(suggested));
            saveSettings(true);
            Toast.makeText(this,s("تم ضبط فرق الساعة إلى أقرب حد زمني. أعد المعايرة إذا لم تكن ضغطة الزر لحظة الإغلاق تمامًا.",
                "Offset aligned to the nearest cycle boundary. Recalibrate if the button was not tapped exactly at candle close."),
                Toast.LENGTH_LONG).show();
        } catch(Exception e) {
            Toast.makeText(this,e.getMessage()==null?s("تعذر ضبط التوقيت","Unable to calibrate timing"):e.getMessage(),Toast.LENGTH_LONG).show();
        }
    }

    private void beginCapture() {
        if(!saveSettings(false)) return;
        if(Build.VERSION.SDK_INT>=33 && !notificationPromptHandled &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
            notificationPromptHandled=true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATIONS);
            return;
        }
        requestOverlayAndCapture();
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==OVERLAY) {
            if(waitingForOverlay && Settings.canDrawOverlays(this)) {
                waitingForOverlay=false;
                beginCapture();
            }
        } else if(request==CAPTURE && result==RESULT_OK && data!=null) {
            Intent service=new Intent(this,Monitor.class);
            service.putExtra("code",result);
            service.putExtra("data",data);
            if(Build.VERSION.SDK_INT>=26) startForegroundService(service); else startService(service);
            status.setText(s("جارٍ بدء مراقبة الشاشة…","Starting screen monitor…"));
        } else if(request==CAPTURE) {
            Toast.makeText(this,s("لم يتم منح إذن التقاط الشاشة","Screen-capture permission was not granted"),Toast.LENGTH_SHORT).show();
        } else if(request==PICK_OHLC && result==RESULT_OK && data!=null && data.getData()!=null) {
            runOhlcImport(data.getData());
        } else if(request==PICK_TRAINING && result==RESULT_OK && data!=null && data.getData()!=null) {
            importTrainingCsv(data.getData());
        } else if(request==PICK_OTC_ZIP && result==RESULT_OK && data!=null && data.getData()!=null) {
            runOtcZipImport(data.getData());
        } else if(request==SAVE_OTC_ZIP && result==RESULT_OK && data!=null && data.getData()!=null) {
            writeOtcBatchZip(data.getData());
        } else if(request==SAVE_LIVE_BIAS_CSV && result==RESULT_OK && data!=null && data.getData()!=null) {
            writeLiveBiasCsv(data.getData());
        }
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==NOTIFICATIONS) {
            if(results.length==0 || results[0]!=PackageManager.PERMISSION_GRANTED)
                Toast.makeText(this,s("الإشعارات متوقفة؛ قد لا تظهر تنبيهات ما قبل الدورة.",
                    "Notifications are disabled; pre-cycle alerts may be hidden."),Toast.LENGTH_LONG).show();
            requestOverlayAndCapture();
        }
    }

    private void requestOverlayAndCapture() {
        if(!Settings.canDrawOverlays(this)) {
            waitingForOverlay=true;
            Intent i=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()));
            startActivityForResult(i,OVERLAY);
            return;
        }
        MediaProjectionManager manager=(MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(manager.createScreenCaptureIntent(),CAPTURE);
    }

    private void labelOutcome(int label) {
        Intent i=new Intent(this,Monitor.class);
        i.setAction(Monitor.ACTION_LABEL);
        i.putExtra("label",label);
        if(Build.VERSION.SDK_INT>=26) startService(i); else startService(i);
        Toast.makeText(this,s("تم إرسال التسمية؛ تحقق من الحالة بعد لحظة.","Outcome label submitted; check the status shortly."),
            Toast.LENGTH_SHORT).show();
        ui.postDelayed(this::refreshStatus,700);
    }


    private void pickTrainingCsv() {
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("text/*");
        try { startActivityForResult(pick,PICK_TRAINING); }
        catch(Exception e) {
            Toast.makeText(this,s("تعذر فتح منتقي ملفات CSV","Unable to open CSV file picker"),Toast.LENGTH_LONG).show();
        }
    }

    private void importTrainingCsv(Uri uri) {
        Toast.makeText(this,s("جارٍ استيراد سجل التدريب السابق…","Importing previous training history…"),Toast.LENGTH_SHORT).show();
        researchExecutor.execute(() -> {
            LearningStore importedStore=new LearningStore(this);
            try {
                java.io.InputStream input=getContentResolver().openInputStream(uri);
                if(input==null) throw new java.io.IOException("Cannot open selected CSV");
                int imported=importedStore.importExportCsv(input);
                importedStore.close();
                int trained=CandleModel.train(this);
                runOnUiThread(() -> {
                    if(isFinishing() || modelStats==null) return;
                    refreshStatus();
                    Toast.makeText(this,s("تم استيراد ","Imported ")+imported+
                        s(" نتيجة تدريب مكتملة. أُعيد فحص النموذج."," completed outcomes. The model was re-evaluated."),
                        Toast.LENGTH_LONG).show();
                });
            } catch(Exception e) {
                importedStore.close();
                String error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(() -> Toast.makeText(this,
                    s("تعذر استيراد CSV: ","CSV import failed: ")+error,Toast.LENGTH_LONG).show());
            }
        });
    }

    private void exportCsv() {
        String csv=learningStore.exportCsv();
        Intent send=new Intent(Intent.ACTION_SEND);
        send.setType("text/csv");
        send.putExtra(Intent.EXTRA_SUBJECT,s("عينات Quotex Lens المصنفة","Quotex Lens labeled chart samples"));
        send.putExtra(Intent.EXTRA_TEXT,csv);
        startActivity(Intent.createChooser(send,s("تصدير بيانات التدريب","Export training data")));
    }




    private void pickSaveLiveBiasCsv() {
        Intent create=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        create.addCategory(Intent.CATEGORY_OPENABLE);
        create.setType("text/csv");
        create.putExtra(Intent.EXTRA_TITLE,"Quotex-Live-Bias-Snapshots.csv");
        try { startActivityForResult(create,SAVE_LIVE_BIAS_CSV); }
        catch(Exception e) {
            Toast.makeText(this,s("تعذر فتح نافذة حفظ سجل الشموع","Unable to open the snapshot export dialog"),Toast.LENGTH_LONG).show();
        }
    }

    private void writeLiveBiasCsv(Uri uri) {
        Toast.makeText(this,s("جارٍ تجهيز سجل اللقطات…","Preparing live chart snapshot log…"),Toast.LENGTH_SHORT).show();
        researchExecutor.execute(() -> {
            LearningStore exportStore=new LearningStore(this);
            try {
                String csv=exportStore.exportLiveBiasCsv();
                java.io.OutputStream output=getContentResolver().openOutputStream(uri);
                if(output==null) throw new java.io.IOException("Cannot open CSV destination");
                try(java.io.OutputStream out=output) {
                    out.write(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    out.flush();
                }
                LearningStore.LiveBiasStats stats=exportStore.liveBiasStats();
                runOnUiThread(() -> Toast.makeText(this,
                    s("تم حفظ ","Saved ")+stats.total+s(" لقطة. المعلّمة يدويًا: "," snapshots. Manually labeled: ")+
                    stats.manualLabels+s("؛ التقديرات البصرية منفصلة: ","; visual estimates remain separate: ")+
                    stats.visualEstimateLabels,Toast.LENGTH_LONG).show());
            } catch(Exception e) {
                String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(() -> Toast.makeText(this,
                    s("فشل تصدير السجل: ","Snapshot export failed: ")+message,Toast.LENGTH_LONG).show());
            } finally {
                exportStore.close();
            }
        });
    }

    private EditText plainField(String hint,boolean secret) {
        EditText e=new EditText(this);
        e.setSingleLine(true); e.setTextSize(13); e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.rgb(104,121,139)); e.setHint(hint);
        e.setInputType(secret ? android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD :
            android.text.InputType.TYPE_CLASS_TEXT);
        e.setPadding(dp(9),dp(5),dp(9),dp(5));
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(Color.rgb(10,19,30)); bg.setCornerRadius(dp(9));
        bg.setStroke(dp(1),Color.rgb(48,68,88)); e.setBackground(bg);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(45));
        lp.topMargin=dp(5); e.setLayoutParams(lp);
        return e;
    }

    private void runQuotexSandboxDownload() {
        String symbol=otcSymbolInput.getText().toString().trim();
        researchStats.setText(s("جارٍ جلب عينة Sandbox التاريخية الثابتة، لا بيانات حية…",
            "Fetching fixed historical sandbox candles; this is not live market data…"));
        researchExecutor.execute(() -> {
            try {
                OhlcResearch.Report report=OhlcResearch.downloadQuotexSandboxAndTrain(this,symbol);
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(report.summary);
                });
            } catch(Exception e) {
                final String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(s("تعذر تنزيل عينة Sandbox: ","Sandbox download failed: ")+message);
                });
            }
        });
    }


    private void runQuotexOtcBatchDownload() {
        String key=otcApiKeyInput.getText().toString().trim();
        if(key.isEmpty()) {
            Toast.makeText(this,s("أدخل مفتاح OTCFeed المجاني. لا تدخل كلمة مرور Quotex.",
                "Enter your free OTCFeed API key. Never enter your Quotex password."),
                Toast.LENGTH_LONG).show();
            return;
        }
        String preferred=otcSymbolInput.getText().toString().trim();
        researchStats.setText(s("سيكتشف التطبيق رموز Quotex OTC المتاحة ويجمع حتى خمسة أزواج، مع إبقاء كل زوج مستقلًا وتراكم شموعه محليًا…",
            "Discovering available Quotex OTC symbols; collecting up to five pairs separately and accumulating each pair locally…"));
        researchExecutor.execute(() -> {
            try {
                OhlcResearch.BatchReport report=OhlcResearch.discoverAndTrainTopQuotexSymbols(this,key,preferred);
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(report.summary);
                    if(otcApiKeyInput!=null) otcApiKeyInput.setText("");
                });
            } catch(Exception e) {
                final String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(s("فشل جمع بيانات OTC: ","OTC batch collection failed: ")+message);
                    if(otcApiKeyInput!=null) otcApiKeyInput.setText("");
                });
            }
        });
    }


    private void pickOtcZip() {
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("application/zip");
        try { startActivityForResult(pick,PICK_OTC_ZIP); }
        catch(Exception e) { Toast.makeText(this,s("تعذر فتح منتقي ملفات ZIP","Unable to open ZIP file picker"),Toast.LENGTH_LONG).show(); }
    }

    private void runOtcZipImport(Uri uri) {
        researchStats.setText(s("جارٍ التحقق من مصدر الحزمة ودمج كل زوج على حدة ثم إعادة التدريب…",
            "Verifying package provenance, merging each pair separately, and retraining…"));
        researchExecutor.execute(() -> {
            try {
                java.io.InputStream input=getContentResolver().openInputStream(uri);
                if(input==null) throw new java.io.IOException("Cannot open selected ZIP");
                OhlcResearch.BatchReport report=OhlcResearch.importQuotexPairScanZip(this,input);
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(report.summary);
                });
            } catch(Exception e) {
                final String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(s("رفض استيراد حزمة OTC: ","OTC ZIP import rejected: ")+message);
                });
            }
        });
    }

    private void exportOtcBatchZip() {
        Intent create=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        create.addCategory(Intent.CATEGORY_OPENABLE);
        create.setType("application/zip");
        create.putExtra(Intent.EXTRA_TITLE,"Quotex-OTC-Training.zip");
        try { startActivityForResult(create,SAVE_OTC_ZIP); }
        catch(Exception e) {
            Toast.makeText(this,s("تعذر فتح نافذة حفظ الملف","Unable to open the save dialog"),Toast.LENGTH_LONG).show();
        }
    }

    private void writeOtcBatchZip(Uri uri) {
        researchStats.setText(s("جارٍ تجهيز ملفات CSV وتقارير كل زوج…","Preparing CSV files and per-symbol model reports…"));
        researchExecutor.execute(() -> {
            try {
                java.io.File folder=new java.io.File(getFilesDir(),"quotex_otc_training");
                java.io.File[] files=folder.listFiles((dir,name)->name.endsWith("_1m.csv") && !name.contains("_sandbox"));
                if(files==null) files=new java.io.File[0];
                java.util.Arrays.sort(files,java.util.Comparator.comparing(java.io.File::getName));
                java.io.OutputStream raw=getContentResolver().openOutputStream(uri);
                if(raw==null) throw new java.io.IOException("Cannot open destination");
                try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(raw)) {
                    StringBuilder index=new StringBuilder("Quotex OTC research export\nPairs are independent; do not pool their labels.\n\n");
                    for(java.io.File csv:files) {
                        String safe=csv.getName().substring(0,csv.getName().length()-"_1m.csv".length());
                        String symbol=safe.toUpperCase(Locale.US);
                        android.content.SharedPreferences pref=getSharedPreferences("ohlc_research_"+safe,0);
                        String summary=pref.getString("summary","No model collected for "+symbol);
                        index.append("===== ").append(symbol).append(" =====\n").append(summary).append("\n\n");
                        if(csv.isFile()) {
                            zip.putNextEntry(new java.util.zip.ZipEntry("candles/"+csv.getName()));
                            try(java.io.InputStream in=new java.io.BufferedInputStream(new java.io.FileInputStream(csv))) {
                                byte[] buffer=new byte[8192]; int n;
                                while((n=in.read(buffer))!=-1) zip.write(buffer,0,n);
                            }
                            zip.closeEntry();
                        }
                        String weights=pref.getString("weights","");
                        if(!weights.isEmpty()) {
                            zip.putNextEntry(new java.util.zip.ZipEntry("models/"+safe+"_weights.txt"));
                            zip.write(weights.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            zip.closeEntry();
                        }
                    }
                    zip.putNextEntry(new java.util.zip.ZipEntry("reports/index.txt"));
                    zip.write(index.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    zip.closeEntry();
                }
                runOnUiThread(() -> {
                    if(!isFinishing() && researchStats!=null)
                        researchStats.setText(s("تم تصدير البيانات والتقارير. افحص أداء كل زوج مقابل خط الأساس.",
                            "OTC datasets and reports exported. Check each pair against its baseline."));
                });
            } catch(Exception e) {
                final String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(() -> {
                    if(!isFinishing() && researchStats!=null)
                        researchStats.setText(s("فشل تصدير بيانات OTC: ","OTC export failed: ")+message);
                });
            }
        });
    }

    private void runQuotexOtcDownload() {
        String key=otcApiKeyInput.getText().toString().trim();
        String symbol=otcSymbolInput.getText().toString().trim();
        if(key.isEmpty()) {
            Toast.makeText(this,s("أدخل مفتاح المزوّد المجاني، وليس كلمة مرور Quotex.","Enter the free provider API key, not your Quotex password."),Toast.LENGTH_LONG).show();
            return;
        }
        researchStats.setText(s("جارٍ جلب شموع OTC المكتملة وفرزها ثم تدريب النموذج واختباره…",
            "Fetching closed OTC candles, sorting them, then training and testing the model…"));
        researchExecutor.execute(() -> {
            try {
                OhlcResearch.Report report=OhlcResearch.downloadQuotexOtcAndTrain(this,key,symbol);
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(report.summary);
                    if(otcApiKeyInput!=null) otcApiKeyInput.setText("");
                });
            } catch(Exception e) {
                final String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(s("تعذر جلب شموع OTC أو تدريبها: ","OTC retrieval/training failed: ")+message);
                    if(otcApiKeyInput!=null) otcApiKeyInput.setText("");
                });
            }
        });
    }

    private void pickOhlcCsv() {
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("*/*");
        pick.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"text/csv","text/comma-separated-values","application/vnd.ms-excel","text/plain"});
        try { startActivityForResult(pick,PICK_OHLC); }
        catch(Exception e) { Toast.makeText(this,s("تعذر فتح منتقي الملفات","Unable to open file picker"),Toast.LENGTH_LONG).show(); }
    }

    private void runOhlcDownload() {
        researchStats.setText(s("جارٍ تنزيل ملف EUR/USD المرجعي ثم تدريبه واختباره زمنيًا…",
            "Downloading EUR/USD reference candles, then training and running chronological tests…"));
        researchExecutor.execute(() -> {
            try {
                OhlcResearch.Report report=OhlcResearch.downloadAndTrain(this);
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(report.summary);
                });
            } catch(Exception e) {
                final String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(s("فشل تنزيل/تدريب بيانات OHLC: ","OHLC download/training failed: ")+message);
                });
            }
        });
    }

    private void runOhlcImport(Uri uri) {
        researchStats.setText(s("جارٍ قراءة ملف OHLC وفحص التسلسل…","Reading and validating OHLC file…"));
        researchExecutor.execute(() -> {
            try {
                java.io.InputStream input=getContentResolver().openInputStream(uri);
                if(input==null) throw new java.io.IOException("Cannot open selected file");
                OhlcResearch.Report report=OhlcResearch.importAndTrain(this,input,"User-imported OHLC CSV");
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(report.summary);
                });
            } catch(Exception e) {
                final String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(() -> {
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(s("ملف OHLC غير صالح أو تعذرت قراءته: ","Invalid OHLC file or read error: ")+message);
                });
            }
        });
    }

    private void scheduleDailyOtcSync() {
        Constraints constraints=new Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED).build();
        PeriodicWorkRequest request=new PeriodicWorkRequest.Builder(
            OtcFeedSyncWorker.class,24,java.util.concurrent.TimeUnit.HOURS)
            .setConstraints(constraints).build();
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "quotex-otc-daily-sync",ExistingPeriodicWorkPolicy.KEEP,request);
    }

    private void connectOtcFeed() {
        String key=otcApiKeyInput.getText().toString().trim();
        if(!key.startsWith("otcf_")) {
            Toast.makeText(this,s("مفتاح غير صحيح. أنشئ مفتاح OTCFeed المجاني أولًا.","Invalid key. Create a free OTCFeed key first."),
                Toast.LENGTH_LONG).show();
            return;
        }
        try {
            OtcApiKeyStore.save(this,key);
            otcApiKeyInput.setText("");
            getSharedPreferences("otc_feed",0).edit().remove("last_sync_day").apply();
            Toast.makeText(this,s("حُفظ المفتاح مشفرًا على الجهاز. بدأ جمع البيانات.","Key encrypted on device. Data collection started."),
                Toast.LENGTH_LONG).show();
            syncOtcIfDue(true);
        } catch(Exception e) {
            Toast.makeText(this,s("تعذر حفظ المفتاح بأمان: ","Could not securely save the key: ")+e.getMessage(),
                Toast.LENGTH_LONG).show();
        }
    }

    private void syncOtcIfDue() { syncOtcIfDue(false); }

    private void syncOtcIfDue(boolean force) {
        if(otcSyncRunning || researchStats==null) return;
        final String key;
        try { key=OtcApiKeyStore.load(this); }
        catch(Exception e) {
            researchStats.setText(s("تعذر فك تشفير مفتاح OTCFeed. أعد إدخاله.","Cannot decrypt OTCFeed key. Enter it again."));
            return;
        }
        if(key==null || key.trim().isEmpty()) return;
        String today=LocalDate.now(ZoneOffset.UTC).toString();
        android.content.SharedPreferences prefs=getSharedPreferences("otc_feed",0);
        if(!force && today.equals(prefs.getString("last_attempt_day",""))) return;
        otcSyncRunning=true;
        prefs.edit().putString("last_attempt_day",today).apply();
        researchStats.setText(s("جارٍ جلب شموع Quotex OTC المكتملة وتحديث النماذج المنفصلة…",
            "Fetching completed Quotex OTC candles and updating separate per-pair models…"));
        researchExecutor.execute(() -> {
            try {
                OhlcResearch.BatchReport report=OtcFeedSync.sync(this,key);
                runOnUiThread(() -> {
                    otcSyncRunning=false;
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(report.summary);
                    refreshStatus();
                });
            } catch(Exception e) {
                String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                getSharedPreferences("otc_feed",0).edit().putString("last_error",message).apply();
                runOnUiThread(() -> {
                    otcSyncRunning=false;
                    if(isFinishing() || researchStats==null) return;
                    researchStats.setText(s("فشل مزامنة شموع OTC: ","OTC candle sync failed: ")+message+
                        s("\nتحقق من المفتاح والاتصال وحدود الخطة المجانية.","\nCheck the key, connection and free-plan limits."));
                });
            }
        });
    }

    private void refreshStatus() {
        if(isFinishing() || status==null || modelStats==null) return;
        android.content.SharedPreferences p=getSharedPreferences("lens_runtime",0);
        String state=p.getString("status",s("المراقبة متوقفة","Monitor is stopped"));
        String detail=p.getString("detail",s("ابدأ تحليل الشاشة لفحص منطقة الرسم المحددة.",
            "Start screen analysis to inspect the selected chart region."));
        String prediction=p.getString("prediction",s("لا يوجد تنبؤ حتى الآن","No prediction yet"));
        String countdown=p.getString("countdown","");
        String liveBias=p.getString("live_visual_bias","WAIT");
        int liveStrength=p.getInt("live_visual_strength",0);
        String liveLine=s("اتجاه الرسم المرئي: ","Visible chart direction: ")+liveBias+
            (("UP".equals(liveBias)||"DOWN".equals(liveBias)?" • "+s("مؤشر بصري ","visual index ")+liveStrength+"/100":""))+
            " • "+s("ليس توقعًا للشمعة القادمة","not a next-candle forecast");
        status.setText(state);
        int detectedCandles=p.getInt("detected_candles",0);
        String candleLine=s("الشموع المكتشفة فعليًا: ","Candles detected on screen: ")+detectedCandles+
            (detectedCandles<6?" / 6":" • "+s("الحد الأدنى متوفر","minimum reached"));
        scan.setText(candleLine+"\n"+detail+"\n"+liveLine+"\n"+prediction+
            (countdown.length()>0?"\n"+countdown:""));

        LearningStore.Stats stats=learningStore.stats();
        LearningStore.LiveBiasStats liveStats=learningStore.liveBiasStats();
        android.content.SharedPreferences model=getSharedPreferences("lens_model",0);
        boolean ready=model.getBoolean("ready",false);
        StringBuilder text=new StringBuilder();
        text.append(s("مجموعة التدريب النشطة (آلي بصري + يدوي): ","Active training pool (automatic visual + manual): ")).append(stats.trainingTotal).append("/650")
            .append("  •  UP: ").append(stats.trainingUp).append("  •  DOWN: ").append(stats.trainingDown)
            .append("\n").append(s("نتائج آلية مستنتجة من الشاشة (ليست بيانات وسيط مؤكدة): ","Automatic screen-inferred outcomes (not broker-verified): "))
            .append(stats.automatic).append("  •  UP: ").append(stats.automaticUp).append("  •  DOWN: ").append(stats.automaticDown)
            .append("\n").append(s("نتائج أكدها المستخدم يدويًا: ","Manually confirmed outcomes: ")).append(stats.total).append(" • ").append(s("تُستخدم لقياس أداء الإشارات","used for signal-performance metrics"))
            .append("\n").append(s("عينات بصرية تاريخية تقديرية (لا تدخل التدريب): ","Historical weak visual labels (excluded from training): ")).append(stats.visual)
            .append("\n").append(s("عينات تنتظر التسمية: ","Pending labels: ")).append(stats.pending)
            .append("\n").append(s("حالة التدريب التلقائي: ","Automatic training status: "))
                .append(p.getString("auto_training",s("بانتظار عينات مؤهلة جديدة.","Waiting for eligible new outcomes.")))
            .append("\n").append(s("دقة تنبؤات سابقة خارج التدريب: ","Recorded live-call hit rate: "))
                .append(stats.predictions==0?s("غير متاحة","not available"):Math.round(stats.accuracy*100)+"%")
                .append(" (").append(stats.predictions).append(")")
            .append("\nBrier: ").append(stats.predictions==0?s("غير متاح","not available"):String.format(Locale.US,"%.3f",stats.brier))
            .append("\n").append(s("حالة النموذج: ","Model: ")).append(ready?s("مؤهل بعد الاختبار","qualified after holdout"):(stats.trainingTotal>=650 && model.getBoolean("validation_available",false)?s("تدرب لكنه لم يجتز شرط الأفضلية","trained but failed the edge gate"):s("جمع العينات","collecting samples")));

        text.append("\n").append(s("لقطات ما قبل الشمعة: ","Pre-candle screen snapshots: ")).append(liveStats.total)
            .append(" • ").append(s("موسومة: ","labeled: ")).append(liveStats.labeled)
            .append(" • ").append(s("يدويًا: ","manual: ")).append(liveStats.manualLabels)
            .append(" • ").append(s("تقدير بصري: ","visual estimates: ")).append(liveStats.visualEstimateLabels);

        if(model.getBoolean("validation_available",false)) {
            text.append("\n").append(s("اختبار زمني محجوز (آخر 20%): ","Chronological holdout (last 20%): "))
                .append(Math.round(model.getFloat("validation_accuracy",0)*100)).append("% • Brier ")
                .append(String.format(Locale.US,"%.3f",model.getFloat("validation_brier",0)))
                .append(" • n=").append(model.getInt("validation_count",0))
                .append("\n").append(s("خط الأساس للفئة الأكثر تكرارًا: ","Majority-class baseline: "))
                .append(Math.round(model.getFloat("validation_baseline",0)*100)).append("%")
                .append("\n").append(s("الحد السفلي لفاصل الثقة 95%: ","95% Wilson lower bound: "))
                .append(Math.round(model.getFloat("validation_wilson_lower",0)*100)).append("%")
                .append("\n").append(s("اجتاز شرط الأفضلية المستقلة: ","Passed strict out-of-sample gate: "))
                .append(model.getBoolean("validation_qualified",false)?s("نعم","YES"):s("لا — لا توجد إشارة","NO — no signal"));
        } else {
            text.append("\n").append(s("التدريب التلقائي يحتاج 650 نتيجة مكتملة مستنتجة من الرسم أو مؤكدة يدويًا، منها 150 على الأقل لكل اتجاه، ثم اجتياز الاختبار الزمني المحجوز.",
                "Automatic training requires 650 completed screen-inferred or manually confirmed outcomes, at least 150 per direction, and a passing chronological holdout."));
        }
        modelStats.setText(text.toString());
    }

    private void hideKeyboard() {
        try {
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(content.getWindowToken(),0);
        } catch(Exception ignored) {}
    }
    private int num(EditText e) { return Integer.parseInt(e.getText().toString().trim()); }
    private int dp(float v) { return (int)(v*getResources().getDisplayMetrics().density+0.5f); }

    private LinearLayout card() {
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(15),dp(15),dp(15),dp(15));
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(Color.rgb(18,30,44));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1),Color.rgb(39,57,76));
        box.setBackground(bg);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(12);
        box.setLayoutParams(lp);
        return box;
    }
    private LinearLayout section(String title,String description) {
        LinearLayout wrap=new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        TextView h=text(title,13,Color.rgb(77,211,190),true);
        TextView d=text(description,11,Color.rgb(171,184,199),false);
        d.setLineSpacing(dp(2),1f);
        d.setPadding(0,dp(5),0,dp(10));
        wrap.addView(h);
        wrap.addView(d);
        return wrap;
    }
    private TextView text(String value,int size,int color,boolean bold) {
        TextView t=new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if(bold) t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        t.setGravity(Gravity.START);
        return t;
    }
    private LinearLayout horizontal() {
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }
    private LinearLayout fieldWrap(String label,EditText edit) {
        LinearLayout wrap=new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        TextView t=text(label,9,Color.rgb(160,178,195),true);
        wrap.addView(t);
        wrap.addView(edit);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        lp.rightMargin=dp(5);
        wrap.setLayoutParams(lp);
        return wrap;
    }
    private EditText field(String hint) {
        EditText e=new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(14);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.rgb(104,121,139));
        e.setHint(hint);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        e.setPadding(dp(7),dp(4),dp(7),dp(4));
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(Color.rgb(10,19,30));
        bg.setCornerRadius(dp(9));
        bg.setStroke(dp(1),Color.rgb(48,68,88));
        e.setBackground(bg);
        e.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(42)));
        return e;
    }
    private Button button(String label,boolean primary) {
        Button b=new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setTextColor(primary?Color.rgb(6,23,29):Color.WHITE);
        GradientDrawable bg=new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(primary?Color.rgb(77,211,190):Color.rgb(34,49,66));
        b.setBackground(bg);
        b.setPadding(dp(8),0,dp(8),0);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(47));
        lp.topMargin=dp(5);
        b.setLayoutParams(lp);
        return b;
    }
    private View space(int height) {
        View v=new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1,dp(height)));
        return v;
    }

    @Override protected void onResume() { super.onResume(); ui.post(refresh); syncOtcIfDue(); }
    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(refresh); }
    @Override protected void onDestroy() {
        researchExecutor.shutdownNow();
        if(learningStore!=null) learningStore.close();
        super.onDestroy();
    }
}
