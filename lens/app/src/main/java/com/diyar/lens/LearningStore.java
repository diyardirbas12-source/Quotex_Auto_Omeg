package com.diyar.lens;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class LearningStore extends SQLiteOpenHelper {
    static final class Sample {
        final double[] features; final int label;
        Sample(double[] features,int label) { this.features=features; this.label=label; }
    }
    static final class Pending {
        final long id,cycleEnd; final double[] features; final double predicted; final boolean signal;
        Pending(long id,long cycleEnd,double[] features,double predicted,boolean signal) {
            this.id=id; this.cycleEnd=cycleEnd; this.features=features; this.predicted=predicted; this.signal=signal;
        }
    }
    static final class Stats {
        int total,up,down,pending,predictions,correct;
        double accuracy,brier;
    }

    LearningStore(Context context) { super(context,"quotex_lens_learning.db",null,1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE samples (id INTEGER PRIMARY KEY AUTOINCREMENT, created_at INTEGER NOT NULL, features TEXT NOT NULL, label INTEGER NOT NULL, predicted REAL NOT NULL, signal INTEGER NOT NULL, interval_seconds INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE pending (id INTEGER PRIMARY KEY AUTOINCREMENT, created_at INTEGER NOT NULL, cycle_end INTEGER NOT NULL, features TEXT NOT NULL, predicted REAL NOT NULL, signal INTEGER NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {}

    static String pack(double[] features) {
        if(features==null || features.length!=8) return null;
        StringBuilder csv=new StringBuilder();
        for(int i=0;i<features.length;i++) {
            if(i>0) csv.append(',');
            csv.append(String.format(Locale.US,"%.7f",features[i]));
        }
        return csv.toString();
    }
    static double[] unpack(String raw) {
        if(raw==null) return null;
        String[] parts=raw.split(",");
        if(parts.length!=8) return null;
        double[] f=new double[8];
        try { for(int i=0;i<8;i++) f[i]=Double.parseDouble(parts[i]); }
        catch(NumberFormatException e) { return null; }
        return f;
    }

    synchronized void addPending(double[] features,double predicted,boolean signal,long cycleEnd) {
        String packed=pack(features);
        if(packed==null) return;
        SQLiteDatabase db=getWritableDatabase();
        ContentValues values=new ContentValues();
        values.put("created_at",System.currentTimeMillis());
        values.put("cycle_end",cycleEnd);
        values.put("features",packed);
        values.put("predicted",predicted);
        values.put("signal",signal?1:0);
        db.insert("pending",null,values);
        db.execSQL("DELETE FROM pending WHERE created_at < ?",new Object[]{System.currentTimeMillis()-86400000L});
        db.execSQL("DELETE FROM pending WHERE id NOT IN (SELECT id FROM pending ORDER BY id DESC LIMIT 100)");
    }

    synchronized Pending takeLatestEligible(long now) {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try(Cursor c=db.rawQuery("SELECT id,cycle_end,features,predicted,signal FROM pending WHERE cycle_end<=? ORDER BY cycle_end DESC LIMIT 1",new String[]{String.valueOf(now)})) {
            if(!c.moveToFirst()) { db.setTransactionSuccessful(); return null; }
            long id=c.getLong(0),end=c.getLong(1);
            double[] f=unpack(c.getString(2));
            double predicted=c.getDouble(3);
            boolean signal=c.getInt(4)==1;
            // Discard older completed cycles: a manual label applies to the most recently closed cycle.
            db.delete("pending","cycle_end<=?",new String[]{String.valueOf(now)});
            db.setTransactionSuccessful();
            return f==null?null:new Pending(id,end,f,predicted,signal);
        } finally { db.endTransaction(); }
    }

    synchronized void add(double[] features,int label,double predicted,boolean signal,int intervalSeconds) {
        String packed=pack(features);
        if(packed==null || (label!=0 && label!=1)) return;
        ContentValues values=new ContentValues();
        values.put("created_at",System.currentTimeMillis());
        values.put("features",packed);
        values.put("label",label);
        values.put("predicted",predicted);
        values.put("signal",signal?1:0);
        values.put("interval_seconds",intervalSeconds);
        getWritableDatabase().insert("samples",null,values);
    }

    synchronized List<Sample> all() {
        List<Sample> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT features,label FROM samples ORDER BY id ASC",null)) {
            while(c.moveToNext()) {
                double[] f=unpack(c.getString(0));
                if(f!=null) out.add(new Sample(f,c.getInt(1)));
            }
        }
        return out;
    }

    synchronized Stats stats() {
        Stats s=new Stats();
        String sql="SELECT COUNT(*), SUM(CASE WHEN label=1 THEN 1 ELSE 0 END), SUM(CASE WHEN label=0 THEN 1 ELSE 0 END), "+
            "SUM(CASE WHEN signal=1 THEN 1 ELSE 0 END), "+
            "SUM(CASE WHEN signal=1 AND ((predicted>=0.5 AND label=1) OR (predicted<0.5 AND label=0)) THEN 1 ELSE 0 END), "+
            "AVG(CASE WHEN signal=1 THEN (predicted-label)*(predicted-label) ELSE NULL END) FROM samples";
        try(Cursor c=getReadableDatabase().rawQuery(sql,null)) {
            if(c.moveToFirst()) {
                s.total=c.getInt(0); s.up=c.getInt(1); s.down=c.getInt(2);
                s.predictions=c.getInt(3); s.correct=c.getInt(4); s.brier=c.isNull(5)?0:c.getDouble(5);
                s.accuracy=s.predictions==0?0:(double)s.correct/s.predictions;
            }
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM pending",null)) { if(c.moveToFirst()) s.pending=c.getInt(0); }
        return s;
    }

    synchronized String exportCsv() {
        StringBuilder out=new StringBuilder("created_at,features,label,predicted,signal,interval_seconds\n");
        try(Cursor c=getReadableDatabase().rawQuery("SELECT created_at,features,label,predicted,signal,interval_seconds FROM samples ORDER BY id ASC",null)) {
            while(c.moveToNext()) {
                out.append(c.getLong(0)).append(",\"").append(c.getString(1)).append("\",")
                   .append(c.getInt(2)).append(",").append(c.getDouble(3)).append(",")
                   .append(c.getInt(4)).append(",").append(c.getInt(5)).append("\n");
            }
        }
        return out.toString();
    }
}
