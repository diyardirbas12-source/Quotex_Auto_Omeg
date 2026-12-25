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

public class Main extends Activity {
    private static final int CAPTURE=41, OVERLAY=42, NOTIFICATIONS=43, PICK_OHLC=44, SAVE_OTC_ZIP=45, PICK_OTC_ZIP=46, PICK_TRAINING=47;
    private LinearLayout content;
    private EditText left,top,right,bottom,interval,offset,threshold,otcApiKeyInput,otcSymbolInput;
    private TextView status,scan,modelStats,researchStats;
    private final ExecutorService researchExecutor=Executors.newSingleThreadExecutor();
    private LearningStore learningStore;
    private boolean waitingForOverlay=false;
    private boolean notificationPromptHandled=false;
    private boolean arabic=true;
    private final android.os.Handler ui=new android.os.Handler();
    private final Runnable refresh=new Runnable() {
        @Override public void run() { refreshStatus(); ui.postDelayed(this,1000); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(10,17,27));
        getWindow().setNavigationBarColor(Color.rgb(10,17,27));
        getWindow().getDecorView().setSystemUiVisibility(0);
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
        content.setPadding(dp(16),dp(18),dp(16),dp(28));
        scroll.addView(content);
        setContentView(scroll);

        LinearLayout hero=card();
        LinearLayout heading=horizontal();
        LinearLayout brandBox=new LinearLayout(this);
        brandBox.setOrientation(LinearLayout.VERTICAL);
        TextView brand=text("QUOTEX LENS",25,Color.WHITE,true);
        TextView subtitle=text(s("تحليل بصري محلي للشموع • وضع التعلّم","LOCAL CANDLE ANALYSIS • LEARNING MODE"),
            10,Color.rgb(77,211,190),true);
        subtitle.setPadding(0,dp(4),0,0);
        brandBox.addView(brand);
        brandBox.addView(subtitle);
        heading.addView(brandBox,new LinearLayout.LayoutParams(0,-2,1));
        Button language=button(s("English","العربية"),false);
        language.setTextSize(11);
        language.setLayoutParams(new LinearLayout.LayoutParams(dp(92),dp(40)));
        language.setOnClickListener(v -> {
            arabic=!arabic;
            getSharedPreferences("lens_ui",0).edit().putBoolean("arabic",arabic).apply();
            buildUi();
            loadSettings();
        });
        heading.addView(language);
        hero.addView(heading);
        TextView version=text("VERSION 0.5.8  •  AUTO VISUAL OUTCOMES",9,Color.rgb(135,154,174),true);
        version.setPadding(0,dp(14),0,0);
        hero.addView(version);
        content.addView(hero);

        LinearLayout statusCard=card();
        status=text(s("المراقبة متوقفة","Monitor is stopped"),16,Color.WHITE,true);
        scan=text(s("ابدأ تحليل الشاشة لفحص منطقة الرسم المحددة.","Start screen analysis to inspect the selected chart region."),
            12,Color.rgb(171,184,199),false);
        scan.setLineSpacing(dp(3),1f);
        statusCard.addView(section(s("الحالة المباشرة","LIVE STATUS"),
            s("تُعرض النتائج الحالية وحالة التقاط الشاشة هنا.","Current analysis and screen-capture state appear here.")));
        statusCard.addView(status);
        statusCard.addView(space(8));
        statusCard.addView(scan);
        content.addView(statusCard);

        LinearLayout settings=card();
        settings.addView(section(s("معايرة الرسم البياني","CHART CALIBRATION"),
            s("أدخل حدود المستطيل كنسب من كامل الشاشة. ضع الشموع والفتائل داخله واستبعد القوائم والأزرار قدر الإمكان.",
              "Enter the rectangle as percentages of the full display. Include candle bodies and wicks; exclude menus and controls.")));
        LinearLayout row1=horizontal();
        left=field(s("يسار %","Left %")); top=field(s("أعلى %","Top %"));
        right=field(s("يمين %","Right %")); bottom=field(s("أسفل %","Bottom %"));
        row1.addView(fieldWrap(s("اليسار","LEFT"),left));
        row1.addView(fieldWrap(s("الأعلى","TOP"),top));
        row1.addView(fieldWrap(s("اليمين","RIGHT"),right));
        row1.addView(fieldWrap(s("الأسفل","BOTTOM"),bottom));
        settings.addView(row1);
        settings.addView(space(12));
        settings.addView(section(s("التوقيت وعتبة الثقة","TIMING & CONFIDENCE"),
            s("الدورة 5–300 ثانية. فرق الساعة يدوي؛ لا يستطيع التطبيق استخراج ساعة خادم الوسيط من ألوان الشاشة.",
              "Cycle: 5–300 seconds. Clock offset is manual; broker server time cannot be recovered from screen colours.")));
        LinearLayout row2=horizontal();
        interval=field(s("الثواني","Seconds"));
        offset=field(s("فرق ms","Offset ms"));
        threshold=field(s("الثقة %","Confidence %"));
        row2.addView(fieldWrap(s("الدورة","CYCLE"),interval));
        row2.addView(fieldWrap(s("فرق الساعة","CLOCK OFFSET"),offset));
        row2.addView(fieldWrap(s("أدنى ثقة","MIN. CONFIDENCE"),threshold));
        settings.addView(row2);
        settings.addView(space(8));
        Button save=button(s("حفظ المعايرة","SAVE CALIBRATION"),true);
        save.setOnClickListener(v -> saveSettings(true));
        settings.addView(save);
        Button sync=button(s("مزامنة عند إغلاق الشمعة","SYNC AT CANDLE CLOSE"),false);
        sync.setOnClickListener(v -> syncClockAtBoundary());
        settings.addView(sync);
        TextView syncNote=text(s("اضغط زر المزامنة في لحظة إغلاق الشمعة الظاهرة. هذه معايرة يدوية وليست اتصالًا بخادم الوسيط.",
            "Tap sync at the exact visible candle-close instant. This is manual calibration, not broker-server synchronization."),
            10,Color.rgb(150,166,183),false);
        syncNote.setPadding(0,dp(6),0,0);
        settings.addView(syncNote);
        content.addView(settings);

        LinearLayout actions=card();
        actions.addView(section(s("مراقبة الشاشة","SCREEN MONITOR"),
            s("يلزم إذن التقاط الشاشة في كل تشغيل. اللوحة العائمة للعرض فقط؛ لا ينفذ التطبيق نقرات أو صفقات.",
              "Screen-capture consent is required each run. The floating panel is informational; the app never clicks or places trades.")));
        Button start=button(s("بدء تحليل الشاشة","START SCREEN ANALYSIS"),true);
        start.setOnClickListener(v -> beginCapture());
        actions.addView(start);
        Button stop=button(s("إيقاف المراقبة","STOP MONITORING"),false);
        stop.setOnClickListener(v -> {
            stopService(new Intent(this,Monitor.class));
            status.setText(s("تم طلب إيقاف المراقبة","Monitor stop requested"));
        });
        actions.addView(stop);
        content.addView(actions);

        LinearLayout learning=card();
        learning.addView(section(s("التعلّم المحلي والتحقق","LOCAL LEARNING & VALIDATION"),
            s("يجمع التطبيق نتائج مرئية آليًا بعد انتهاء الدورة وثبات الشمعة عبر عدة إطارات. اضبط الدورة لتساوي إطار الشمعة في Quotex، وثبّت الأصل والتكبير؛ هذه تقديرات بصرية وليست OHLC موثقة.",
              "After each target cycle, the app attempts an automatic visual outcome label only after repeated stable frames. Match this cycle length to the chart candle period and keep asset and zoom unchanged; these remain visual estimates, not verified OHLC.")));
        modelStats=text(s("العينات المسجلة: 0","Labeled examples: 0"),12,Color.rgb(184,198,212),false);
        modelStats.setLineSpacing(dp(4),1f);
        learning.addView(modelStats);
        learning.addView(space(10));
        TextView note=text(s("تُسجّل النتائج تلقائيًا عند توفر شمعة مستقرة. يمكن استخدام الزرين أدناه للتصحيح اليدوي عند الحاجة. لا يسمح النموذج بإشارة قبل 650 نتيجة مكتملة (آلية أو يدوية) واجتياز الاختبار الزمني المستقل:","Outcomes are recorded automatically when a stable candle is available. The buttons below are optional manual corrections. Signals remain disabled until 650 completed outcomes (automatic or manual) and a passing chronological holdout:"),
            12,Color.WHITE,false);
        learning.addView(note);
        learning.addView(space(6));
        LinearLayout labels=horizontal();
        Button up=button(s("النتيجة الفعلية: صعود","ACTUAL: UP"),true);
        Button down=button(s("النتيجة الفعلية: هبوط","ACTUAL: DOWN"),false);
        labels.addView(up,new LinearLayout.LayoutParams(0,dp(48),1));
        labels.addView(down,new LinearLayout.LayoutParams(0,dp(48),1));
        up.setOnClickListener(v -> labelOutcome(1));
        down.setOnClickListener(v -> labelOutcome(0));
        learning.addView(labels);
        Button export=button(s("تصدير بيانات التدريب CSV","EXPORT TRAINING CSV"),false);
        export.setOnClickListener(v -> exportCsv());
        learning.addView(space(8));
        learning.addView(export);
        Button importTraining=button(s("استيراد سجل التدريب السابق CSV","IMPORT PREVIOUS TRAINING CSV"),false);
        importTraining.setOnClickListener(v -> pickTrainingCsv());
        learning.addView(importTraining);

        content.addView(learning);

        LinearLayout ohlc=card();
        ohlc.addView(section(s("مختبر بيانات OHLC الحقيقية","HISTORICAL OHLC RESEARCH"),
            s("نزّل عينة EUR/USD بدقيقة واحدة من مصدر عام مرخّص MIT، أو استورد ملف OHLC خاصًا بك. هذه بيانات فوركس مرجعية وليست شموع Quotex OTC، ولن تُستخدم كتنبؤ مباشر من لقطة الشاشة.",
              "Download public MIT-licensed EUR/USD 1-minute reference data or import your own OHLC CSV. This is Forex reference data, NOT Quotex OTC, and is not connected to live screenshot predictions.")));
        researchStats=text(getSharedPreferences("ohlc_research",0).getString("summary",
            s("لم يتم فحص أي ملف OHLC بعد.","No OHLC dataset has been evaluated yet.")),
            11,Color.rgb(184,198,212),false);
        researchStats.setLineSpacing(dp(3),1f);
        ohlc.addView(researchStats);
        Button download=button(s("تنزيل EUR/USD وتدريب/اختبار محلي","DOWNLOAD EUR/USD + TRAIN/TEST"),true);
        download.setOnClickListener(v -> runOhlcDownload());
        ohlc.addView(space(6));
        ohlc.addView(download);
        Button importCsv=button(s("استيراد ملف OHLC من الهاتف","IMPORT OHLC CSV FROM PHONE"),false);
        importCsv.setOnClickListener(v -> pickOhlcCsv());
        ohlc.addView(importCsv);

        TextView otcHelp=text(s("لجمع شموع OTC من مصدر مستقل: أنشئ مفتاحًا مجانيًا لدى المزوّد، ثم أدخله هنا. لا تدخل كلمة مرور Quotex أو SSID. الخطة المجانية متأخرة 15 دقيقة وتوفر حتى 3 أيام وخمسة رموز مختلفة يوميًا.",
            "For OTC candles from an independent provider: create its free API key and enter it here. Never enter your Quotex password or SSID. Free tier is 15 minutes delayed and limited to up to 3 days and 5 symbols per day."),
            11,Color.rgb(171,184,199),false);
        otcHelp.setLineSpacing(dp(2),1f);
        ohlc.addView(space(12));
        ohlc.addView(section(s("مصدر شموع Quotex OTC (طرف ثالث)","QUOTEX OTC DATA SOURCE (THIRD PARTY)"),
            s("المصدر غير رسمي وغير تابع لـQuotex. المفتاح يُستخدم للطلب عبر HTTPS فقط ولا يحفظه التطبيق على القرص.",
              "The provider is unofficial and not affiliated with Quotex. The key is used for HTTPS requests only and is not stored on disk.")));
        ohlc.addView(otcHelp);
        otcSymbolInput=plainField("EURUSD_otc",false);
        otcSymbolInput.setText("EURUSD_otc");
        ohlc.addView(otcSymbolInput);
        otcApiKeyInput=plainField(s("مفتاح OTCFeed المجاني","Free OTCFeed API key"),true);
        ohlc.addView(otcApiKeyInput);
        Button getKey=button(s("إنشاء مفتاح مجاني للمصدر","CREATE FREE PROVIDER KEY"),false);
        getKey.setOnClickListener(v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://otcfeed.com/signup"))); }
            catch(Exception e) { Toast.makeText(this,s("تعذر فتح صفحة التسجيل","Unable to open signup page"),Toast.LENGTH_LONG).show(); }
        });
        ohlc.addView(getKey);
        Button otcDownload=button(s("جمع شموع OTC وتدريب/اختبار النموذج","FETCH OTC CANDLES + TRAIN/TEST"),true);
        otcDownload.setOnClickListener(v -> runQuotexOtcDownload());
        ohlc.addView(otcDownload);
        Button otcBatch=button(s("اكتشف أفضل خمسة أزواج Quotex OTC واجمعها منفصلة","DISCOVER TOP 5 QUOTEX OTC PAIRS + TRAIN SEPARATELY"),true);
        otcBatch.setOnClickListener(v -> runQuotexOtcBatchDownload());
        ohlc.addView(otcBatch);
        Button exportOtc=button(s("تصدير بيانات OTC والنماذج ZIP","EXPORT OTC DATA + MODELS ZIP"),false);
        exportOtc.setOnClickListener(v -> exportOtcBatchZip());
        ohlc.addView(exportOtc);
        Button importOtcZip=button(s("استيراد ZIP لعدة أزواج OTC وإعادة التدريب","IMPORT MULTI-PAIR OTC ZIP + RETRAIN"),false);
        importOtcZip.setOnClickListener(v -> pickOtcZip());
        ohlc.addView(importOtcZip);
        Button otcSandbox=button(s("تجربة عينة OTC عامة دون مفتاح (Sandbox)","TRAIN PUBLIC OTC SANDBOX SAMPLE (NO KEY)"),false);
        otcSandbox.setOnClickListener(v -> runQuotexSandboxDownload());
        ohlc.addView(otcSandbox);

        content.addView(ohlc);

        LinearLayout disclosure=card();
        TextView disclaimer=text(s(
            "حدود الاستخدام\n\nهذا نموذج تجريبي للتحليل البصري، وليس مصدر أسعار أو بيانات OHLC موثقة ولا يضمن توقع الحركة التالية. مناطق الدعم والمقاومة تقديرات نسبية داخل المستطيل وليست مستويات سعرية. يلزم اختبار زمني كافٍ قبل تفسير النتائج، ولا توجد أوامر تداول آلية.",
            "LIMITATIONS\n\nThis is an experimental visual-analysis model, not a verified price/OHLC feed and not a guarantee of the next move. Support/resistance are relative screen estimates, not price levels. A meaningful chronological test is required; no automated trading is implemented."),
            11,Color.rgb(185,196,209),false);
        disclaimer.setLineSpacing(dp(3),1f);
        disclosure.addView(disclaimer);
        content.addView(disclosure);
    }

    private void loadSettings() {
        android.content.SharedPreferences p=getSharedPreferences("bounds",0);
        left.setText(String.valueOf(p.getInt("l",0)));
        top.setText(String.valueOf(p.getInt("t",20)));
        right.setText(String.valueOf(p.getInt("r",100)));
        bottom.setText(String.valueOf(p.getInt("b",75)));
        interval.setText(String.valueOf(p.getInt("interval",10)));
        offset.setText(String.valueOf(p.getInt("offset",0)));
        threshold.setText(String.valueOf(p.getInt("threshold",62)));
        refreshStatus();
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

    private void refreshStatus() {
        if(isFinishing() || status==null || modelStats==null) return;
        android.content.SharedPreferences p=getSharedPreferences("lens_runtime",0);
        String state=p.getString("status",s("المراقبة متوقفة","Monitor is stopped"));
        String detail=p.getString("detail",s("ابدأ تحليل الشاشة لفحص منطقة الرسم المحددة.",
            "Start screen analysis to inspect the selected chart region."));
        String prediction=p.getString("prediction",s("لا يوجد تنبؤ حتى الآن","No prediction yet"));
        String countdown=p.getString("countdown","");
        status.setText(state);
        scan.setText(detail+"\n"+prediction+(countdown.length()>0?"\n"+countdown:""));

        LearningStore.Stats stats=learningStore.stats();
        android.content.SharedPreferences model=getSharedPreferences("lens_model",0);
        boolean ready=model.getBoolean("ready",false);
        StringBuilder text=new StringBuilder();
        text.append(s("النتائج المكتملة: ","Labeled samples: ")).append(stats.total)
            .append("  •  UP: ").append(stats.up).append("  •  DOWN: ").append(stats.down)
            .append("\n").append(s("نتائج بصرية آلية: ","Automatic visual outcomes: ")).append(stats.automatic)
            .append("\n").append(s("عينات بصرية تاريخية تقديرية (لا تدخل التدريب): ","Historical weak visual labels (excluded from training): ")).append(stats.visual)
            .append("\n").append(s("عينات تنتظر التسمية: ","Pending labels: ")).append(stats.pending)
            .append("\n").append(s("دقة تنبؤات سابقة خارج التدريب: ","Recorded live-call hit rate: "))
                .append(stats.predictions==0?s("غير متاحة","not available"):Math.round(stats.accuracy*100)+"%")
                .append(" (").append(stats.predictions).append(")")
            .append("\nBrier: ").append(stats.predictions==0?s("غير متاح","not available"):String.format(Locale.US,"%.3f",stats.brier))
            .append("\n").append(s("حالة النموذج: ","Model: ")).append(ready?s("مؤهل بعد الاختبار","qualified after holdout"):(stats.total>=650 && model.getBoolean("validation_available",false)?s("تدرب لكنه لم يجتز شرط الأفضلية","trained but failed the edge gate"):s("جمع العينات","collecting samples")));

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
            text.append("\n").append(s("الاختبار الزمني يحتاج نتائج يدوية موثقة وكافية في الاتجاهين.",
                "Holdout requires enough manually verified outcomes and both directions."));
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

    @Override protected void onResume() { super.onResume(); ui.post(refresh); }
    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(refresh); }
    @Override protected void onDestroy() {
        researchExecutor.shutdownNow();
        if(learningStore!=null) learningStore.close();
        super.onDestroy();
    }
}
