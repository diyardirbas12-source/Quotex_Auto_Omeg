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

public class Main extends Activity {
    private static final int CAPTURE=41, OVERLAY=42, NOTIFICATIONS=43;
    private LinearLayout content;
    private EditText left,top,right,bottom,interval,offset,threshold;
    private TextView status,scan,modelStats;
    private LearningStore learningStore;
    private boolean waitingForOverlay=false;
    private boolean notificationPromptHandled=false;
    private final android.os.Handler ui=new android.os.Handler();
    private final Runnable refresh=new Runnable() {
        @Override public void run() { refreshStatus(); ui.postDelayed(this,800); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(10,17,27));
        getWindow().setNavigationBarColor(Color.rgb(10,17,27));
        getWindow().getDecorView().setSystemUiVisibility(0);
        learningStore=new LearningStore(this);
        buildUi();
        loadSettings();
    }

    private void buildUi() {
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(10,17,27));
        content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18),dp(22),dp(18),dp(30));
        scroll.addView(content);
        setContentView(scroll);

        TextView brand=text("QUOTEX LENS",27,Color.WHITE,true);
        content.addView(brand);
        TextView subtitle=text("LOCAL CHART ANALYSIS  •  LEARNING MODE",11,Color.rgb(77,211,190),true);
        subtitle.setPadding(0,dp(5),0,dp(18)); content.addView(subtitle);

        LinearLayout statusCard=card();
        status=text("Monitor is stopped",16,Color.WHITE,true);
        scan=text("Start screen analysis to inspect the selected chart region.",13,Color.rgb(171,184,199),false);
        statusCard.addView(status); statusCard.addView(space(8)); statusCard.addView(scan);
        content.addView(statusCard);

        LinearLayout settings=card();
        settings.addView(section("CHART REGION", "Enter percentages relative to the full phone display. Keep the rectangle around the candle chart only."));
        LinearLayout row1=horizontal(); left=field("Left %"); top=field("Top %"); right=field("Right %"); bottom=field("Bottom %");
        row1.addView(fieldWrap("LEFT",left)); row1.addView(fieldWrap("TOP",top));
        row1.addView(fieldWrap("RIGHT",right)); row1.addView(fieldWrap("BOTTOM",bottom));
        settings.addView(row1);
        settings.addView(space(12));
        settings.addView(section("TIMING & CONFIDENCE", "The 10-second cycle is aligned to the device clock plus your manually measured broker offset."));
        LinearLayout row2=horizontal();
        interval=field("Seconds"); offset=field("Offset ms"); threshold=field("Threshold %");
        row2.addView(fieldWrap("CYCLE",interval)); row2.addView(fieldWrap("OFFSET",offset)); row2.addView(fieldWrap("MIN. CONFIDENCE",threshold));
        settings.addView(row2);
        settings.addView(space(12));
        Button save=button("SAVE CALIBRATION",false);
        save.setOnClickListener(v -> saveSettings(true));
        settings.addView(save);
        content.addView(settings);

        LinearLayout actions=card();
        actions.addView(section("SCREEN MONITOR", "Android asks for screen-capture consent each time. The floating panel is informational; the app never clicks or places trades."));
        Button start=button("START SCREEN ANALYSIS",true);
        start.setOnClickListener(v -> beginCapture());
        actions.addView(start);
        Button stop=button("STOP MONITORING",false);
        stop.setOnClickListener(v -> { stopService(new Intent(this,Monitor.class)); status.setText("Monitor stopped"); });
        actions.addView(stop);
        content.addView(actions);

        LinearLayout learning=card();
        learning.addView(section("ON-DEVICE LEARNING", "The model needs at least 100 labeled cycles, including 30 UP and 30 DOWN. Record the actual direction after each observed cycle closes; training stays on-device."));
        modelStats=text("Labeled examples: 0  •  UP: 0  •  DOWN: 0",13,Color.rgb(184,198,212),false);
        learning.addView(modelStats); learning.addView(space(10));
        TextView note=text("Record the completed candle only after it has closed:",13,Color.WHITE,false);
        learning.addView(note); learning.addView(space(6));
        LinearLayout labels=horizontal();
        Button up=button("ACTUAL: UP",true);
        Button down=button("ACTUAL: DOWN",false);
        labels.addView(up,new LinearLayout.LayoutParams(0,dp(48),1));
        labels.addView(down,new LinearLayout.LayoutParams(0,dp(48),1));
        up.setOnClickListener(v -> labelOutcome(1));
        down.setOnClickListener(v -> labelOutcome(0));
        learning.addView(labels);
        Button export=button("EXPORT TRAINING CSV",false);
        export.setOnClickListener(v -> exportCsv());
        learning.addView(space(8)); learning.addView(export);
        content.addView(learning);

        LinearLayout disclosure=card();
        TextView disclaimer=text("IMPORTANT LIMITATIONS\n\nThis is experimental decision-support software, not a financial adviser or a guaranteed predictor. Visual candle extraction can fail with different chart colors, zoom levels, overlays or layouts. A usable model requires balanced, correctly labeled samples from the same instrument, chart style and cycle. Do not rely on it with real money. No automatic trading is implemented.",12,Color.rgb(185,196,209),false);
        disclosure.addView(disclaimer); content.addView(disclosure);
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
            if(l<0||t<0||r>100||b>100||l>=r||t>=b) throw new IllegalArgumentException("Chart bounds must be ordered from 0 to 100.");
            if(seconds<5||seconds>300) throw new IllegalArgumentException("Cycle must be between 5 and 300 seconds.");
            if(off< -120000 || off>120000) throw new IllegalArgumentException("Clock offset must be within ±120000 ms.");
            if(conf<55||conf>90) throw new IllegalArgumentException("Confidence threshold must be 55–90%.");
            getSharedPreferences("bounds",0).edit().putInt("l",l).putInt("t",t).putInt("r",r).putInt("b",b)
                .putInt("interval",seconds).putInt("offset",off).putInt("threshold",conf).apply();
            hideKeyboard();
            if(showMessage) Toast.makeText(this,"Calibration saved",Toast.LENGTH_SHORT).show();
            return true;
        } catch(Exception e) {
            Toast.makeText(this,e.getMessage()==null?"Invalid settings":e.getMessage(),Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void beginCapture() {
        if(!saveSettings(false)) return;
        if(Build.VERSION.SDK_INT>=33 && !notificationPromptHandled && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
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
            status.setText("Starting screen monitor…");
        } else if(request==CAPTURE) {
            Toast.makeText(this,"Screen-capture permission was not granted",Toast.LENGTH_SHORT).show();
        }
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==NOTIFICATIONS) {
            // Foreground capture remains available even if notification permission is denied.
            if(results.length==0 || results[0]!=PackageManager.PERMISSION_GRANTED)
                Toast.makeText(this,"Notifications are disabled; the overlay and live analysis can still run, but alerts may be hidden.",Toast.LENGTH_LONG).show();
            requestOverlayAndCapture();
        }
    }

    private void requestOverlayAndCapture() {
        if(!Settings.canDrawOverlays(this)) {
            waitingForOverlay=true;
            Intent i=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:"+getPackageName()));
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
        startService(i);
        Toast.makeText(this,label==1?"Outcome recorded as UP":"Outcome recorded as DOWN",Toast.LENGTH_SHORT).show();
        ui.postDelayed(this::refreshStatus,400);
    }

    private void exportCsv() {
        String csv=learningStore.exportCsv();
        Intent send=new Intent(Intent.ACTION_SEND);
        send.setType("text/csv");
        send.putExtra(Intent.EXTRA_SUBJECT,"Quotex Lens labeled chart samples");
        send.putExtra(Intent.EXTRA_TEXT,csv);
        startActivity(Intent.createChooser(send,"Export training data"));
    }

    private void refreshStatus() {
        if(isFinishing()) return;
        android.content.SharedPreferences p=getSharedPreferences("lens_runtime",0);
        String s=p.getString("status","Monitor is stopped");
        String detail=p.getString("detail","Start screen analysis to inspect the selected chart region.");
        String prediction=p.getString("prediction","No prediction yet");
        String countdown=p.getString("countdown","");
        status.setText(s);
        scan.setText(detail+"\n"+prediction+(countdown.length()>0?"\n"+countdown:""));
        LearningStore.Stats stats=learningStore.stats();
        boolean ready=getSharedPreferences("lens_model",0).getBoolean("ready",false);
        modelStats.setText("Labeled examples: "+stats.total+"  •  UP: "+stats.up+"  •  DOWN: "+stats.down+
            "  •  pending: "+stats.pending+
            "\nDirectional hit rate: "+(stats.predictions==0?"not available":Math.round(stats.accuracy*100)+"%")+" across "+stats.predictions+" model calls"+
            "\nBrier score: "+(stats.predictions==0?"not available":String.format(Locale.US,"%.3f",stats.brier))+
            "\nModel: "+(ready?"trained locally":"collecting examples"));
    }

    private void hideKeyboard() {
        try { ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(content.getWindowToken(),0); } catch(Exception ignored) {}
    }
    private int num(EditText e) { return Integer.parseInt(e.getText().toString().trim()); }
    private int dp(float v) { return (int)(v*getResources().getDisplayMetrics().density+0.5f); }
    private LinearLayout card() {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16),dp(15),dp(16),dp(15));
        GradientDrawable bg=new GradientDrawable(); bg.setColor(Color.rgb(20,31,45)); bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1),Color.rgb(37,54,72)); box.setBackground(bg);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.bottomMargin=dp(13);
        box.setLayoutParams(lp); return box;
    }
    private LinearLayout section(String title,String description) {
        LinearLayout wrap=new LinearLayout(this); wrap.setOrientation(LinearLayout.VERTICAL);
        TextView h=text(title,13,Color.rgb(77,211,190),true);
        TextView d=text(description,12,Color.rgb(171,184,199),false); d.setPadding(0,dp(5),0,dp(10));
        wrap.addView(h); wrap.addView(d);
        // Return a compact vertical container so the heading and description remain grouped.
        LinearLayout marker=new LinearLayout(this); marker.setOrientation(LinearLayout.VERTICAL);
        marker.addView(wrap); return marker;
    }
    private TextView text(String value,int size,int color,boolean bold) {
        TextView t=new TextView(this); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        if(bold) t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        t.setGravity(Gravity.START); return t;
    }
    private LinearLayout horizontal() {
        LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }
    private LinearLayout fieldWrap(String label,EditText edit) {
        LinearLayout wrap=new LinearLayout(this); wrap.setOrientation(LinearLayout.VERTICAL);
        TextView t=text(label,9,Color.rgb(160,178,195),true); wrap.addView(t);
        wrap.addView(edit);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1); lp.rightMargin=dp(6);
        wrap.setLayoutParams(lp); return wrap;
    }
    private EditText field(String hint) {
        EditText e=new EditText(this); e.setSingleLine(true); e.setTextSize(15); e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.rgb(104,121,139)); e.setHint(hint); e.setInputType( android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        e.setPadding(dp(8),dp(5),dp(8),dp(5));
        GradientDrawable bg=new GradientDrawable(); bg.setColor(Color.rgb(11,20,31)); bg.setCornerRadius(dp(9)); bg.setStroke(dp(1),Color.rgb(48,68,88));
        e.setBackground(bg); e.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(41))); return e;
    }
    private Button button(String label,boolean primary) {
        Button b=new Button(this); b.setText(label); b.setTextSize(12); b.setAllCaps(false);
        b.setTextColor(primary?Color.rgb(6,23,29):Color.WHITE);
        GradientDrawable bg=new GradientDrawable(); bg.setCornerRadius(dp(12));
        bg.setColor(primary?Color.rgb(77,211,190):Color.rgb(34,49,66)); b.setBackground(bg);
        b.setPadding(dp(10),0,dp(10),0);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(47)); lp.topMargin=dp(5);
        b.setLayoutParams(lp); return b;
    }
    private View space(int height) { View v=new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(1,dp(height))); return v; }

    @Override protected void onResume() { super.onResume(); ui.post(refresh); }
    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(refresh); }
    @Override protected void onDestroy() { if(learningStore!=null) learningStore.close(); super.onDestroy(); }
}
