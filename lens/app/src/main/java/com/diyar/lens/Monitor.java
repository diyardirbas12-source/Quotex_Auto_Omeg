package com.diyar.lens;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.nio.ByteBuffer;
public class Monitor extends Service {
 MediaProjection projection; VirtualDisplay display; ImageReader reader; HandlerThread thread; Handler handler; WindowManager wm; TextView overlay; int w,h; long last; boolean stopped;
 public IBinder onBind(Intent i){return null;}
 public int onStartCommand(Intent i,int flags,int id){
 if(i==null||projection!=null)return START_NOT_STICKY;
 NotificationManager nm=getSystemService(NotificationManager.class);
 nm.createNotificationChannel(new NotificationChannel("monitor","Screen monitor",NotificationManager.IMPORTANCE_LOW));
 PendingIntent pi=PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
 startForeground(1,new Notification.Builder(this,"monitor").setSmallIcon(android.R.drawable.ic_menu_view).setContentTitle("Quotex Lens monitoring").setContentText("Open to stop capture").setContentIntent(pi).setOngoing(true).build());
 try{
 MediaProjectionManager m=getSystemService(MediaProjectionManager.class);
 projection=m.getMediaProjection(i.getIntExtra("code",0),(Intent)i.getParcelableExtra("data"));
 projection.registerCallback(new MediaProjection.Callback(){public void onStop(){stopSelf();}},new Handler(Looper.getMainLooper()));
 android.util.DisplayMetrics d=getResources().getDisplayMetrics();w=d.widthPixels;h=d.heightPixels;
 thread=new HandlerThread("capture");thread.start();handler=new Handler(thread.getLooper());
 reader=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2);
 reader.setOnImageAvailableListener(r->{try(Image im=r.acquireLatestImage()){if(im==null)return;long now=SystemClock.elapsedRealtime();if(now-last<500)return;last=now;
 Image.Plane p=im.getPlanes()[0];ByteBuffer buf=p.getBuffer();int stride=p.getRowStride(),pixel=p.getPixelStride();
 android.content.SharedPreferences s=getSharedPreferences("bounds",0);
 int x0=w*s.getInt("l",0)/100,x1=w*s.getInt("r",100)/100,y0=h*s.getInt("t",20)/100,y1=h*s.getInt("b",75)/100;
 int green=0,red=0;for(int y=y0;y<y1;y+=5)for(int x=x0;x<x1;x+=5){int k=y*stride+x*pixel;if(k+2>=buf.limit())continue;int a=buf.get(k)&255,g=buf.get(k+1)&255,b=buf.get(k+2)&255;if(g>a*1.35&&g>b*1.15&&g>70)green++;else if(a>g*1.4&&a>b*1.2&&a>70)red++;}
 int gr=green,rr=red;new Handler(Looper.getMainLooper()).post(()->{if(overlay!=null)overlay.setText("Screen scan | G "+gr+" R "+rr+" | No signal");});
 }catch(Exception ignored){}},handler);
 display=projection.createVirtualDisplay("Lens",w,h,d.densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,handler);
 showOverlay();
 }catch(Exception e){stopSelf();}
 return START_NOT_STICKY;
 }
 void showOverlay(){if(!SettingsHelper.allowed(this))return;wm=getSystemService(WindowManager.class);overlay=new TextView(this);overlay.setText("Screen scan | No signal");overlay.setTextColor(-1);overlay.setBackgroundColor(0xDD17232B);overlay.setPadding(12,8,12,8);
 WindowManager.LayoutParams p=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,PixelFormat.TRANSLUCENT);p.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;p.y=80;wm.addView(overlay,p);}
 public void onDestroy(){if(overlay!=null&&wm!=null)try{wm.removeView(overlay);}catch(Exception ignored){} if(display!=null)display.release();if(reader!=null)reader.close();if(projection!=null)projection.stop();if(thread!=null)thread.quitSafely();stopForeground(true);super.onDestroy();}
 static class SettingsHelper{static boolean allowed(Context c){return android.provider.Settings.canDrawOverlays(c);}}
}
