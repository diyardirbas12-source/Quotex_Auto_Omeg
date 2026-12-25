package com.diyar.lens;
import android.app.*;
import android.content.*;
import android.media.projection.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
public class Main extends Activity {
 static final int CAPTURE=41, OVERLAY=42;
 LinearLayout layout; EditText left,top,right,bottom;
 public void onCreate(Bundle b){super.onCreate(b);
 layout=new LinearLayout(this); layout.setOrientation(1); layout.setPadding(24,40,24,24); setContentView(layout);
 label("Quotex Lens | Screen monitor"); label("Set chart bounds as percentages of the full screen. Experimental; no trained prediction model.");
 left=field("Left %","0"); top=field("Top %","20"); right=field("Right %","100"); bottom=field("Bottom %","75");
 button("Allow floating window",()->{if(!Settings.canDrawOverlays(this))startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())),OVERLAY);});
 button("Start screen capture",()->startCapture());
 button("Stop monitoring",()->stopService(new Intent(this,Monitor.class)));
 label("Screen capture requires Android permission. Use only with a demo account.");
 }
 void label(String s){TextView v=new TextView(this);v.setText(s);v.setTextSize(17);layout.addView(v);}
 EditText field(String s,String value){EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(2);e.setHint(s);e.setText(value);layout.addView(e);return e;}
 void button(String s,Runnable r){Button b=new Button(this);b.setText(s);layout.addView(b);b.setOnClickListener(v->r.run());}
 int val(EditText e){return Integer.parseInt(e.getText().toString());}
 void startCapture(){try{int l=val(left),t=val(top),r=val(right),b=val(bottom);if(l<0||t<0||r>100||b>100||l>=r||t>=b)throw new Exception();
 getSharedPreferences("bounds",0).edit().putInt("l",l).putInt("t",t).putInt("r",r).putInt("b",b).apply();
 if(!Settings.canDrawOverlays(this)){Toast.makeText(this,"Enable floating window first",0).show();return;}
 MediaProjectionManager m=(MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);startActivityForResult(m.createScreenCaptureIntent(),CAPTURE);
 }catch(Exception e){Toast.makeText(this,"Invalid bounds",0).show();}}
 protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(req==CAPTURE&&res==RESULT_OK&&data!=null){Intent i=new Intent(this,Monitor.class);i.putExtra("code",res);i.putExtra("data",data);startForegroundService(i);}}
}
