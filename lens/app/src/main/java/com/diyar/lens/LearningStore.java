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
        int total,up,down,pending,predictions,correct,visual;
        double accuracy,brier;
    }

    private static final int DATABASE_VERSION=3;
    private static final int MAX_MANUAL_SAMPLES=4000;
    private static final int MAX_VISUAL_SAMPLES=1000;
    private static final int MAX_TRAINING_SAMPLES=2000;

    LearningStore(Context context) {
        super(context,"quotex_lens_learning.db",null,DATABASE_VERSION);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE samples (id INTEGER PRIMARY KEY AUTOINCREMENT, created_at INTEGER NOT NULL, features TEXT NOT NULL, label INTEGER NOT NULL, predicted REAL NOT NULL, signal INTEGER NOT NULL, interval_seconds INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE pending (id INTEGER PRIMARY KEY AUTOINCREMENT, created_at INTEGER NOT NULL, cycle_end INTEGER NOT NULL, features TEXT NOT NULL, predicted REAL NOT NULL, signal INTEGER NOT NULL)");
        db.execSQL("ALTER TABLE samples ADD COLUMN source TEXT NOT NULL DEFAULT 'manual'");
        db.execSQL("CREATE INDEX idx_pending_cycle_end ON pending(cycle_end)");
        db.execSQL("CREATE INDEX idx_samples_created_at ON samples(created_at)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {
        // Version 1 databases remain compatible; indexes are created lazily below.
        if(oldVersion<3) {
            db.execSQL("ALTER TABLE samples ADD COLUMN source TEXT NOT NULL DEFAULT 'manual'");
        }
        if(oldVersion<2) {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_pending_cycle_end ON pending(cycle_end)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_samples_created_at ON samples(created_at)");
        }
    }

    static String pack(double[] features) {
        if(features==null || features.length!=8) return null;
        StringBuilder csv=new StringBuilder();
        for(int i=0;i<features.length;i++) {
            if(Double.isNaN(features[i])||Double.isInfinite(features[i])) return null;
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
        try {
            for(int i=0;i<8;i++) {
                f[i]=Double.parseDouble(parts[i]);
                if(Double.isNaN(f[i])||Double.isInfinite(f[i])) return null;
            }
        } catch(NumberFormatException e) { return null; }
        return f;
    }

    synchronized void addPending(double[] features,double predicted,boolean signal,long cycleEnd) {
        String packed=pack(features);
        if(packed==null || Double.isNaN(predicted) || Double.isInfinite(predicted)) return;
        SQLiteDatabase db=getWritableDatabase();
        // A service restart within the same cycle must not create duplicate labels.
        try(Cursor c=db.rawQuery("SELECT 1 FROM pending WHERE cycle_end=? LIMIT 1",
                new String[]{String.valueOf(cycleEnd)})) {
            if(c.moveToFirst()) return;
        }
        ContentValues values=new ContentValues();
        values.put("created_at",System.currentTimeMillis());
        values.put("cycle_end",cycleEnd);
        values.put("features",packed);
        values.put("predicted",Math.max(0,Math.min(1,predicted)));
        values.put("signal",signal?1:0);
        db.insert("pending",null,values);
        db.execSQL("DELETE FROM pending WHERE created_at < ?",new Object[]{System.currentTimeMillis()-86400000L});
        db.execSQL("DELETE FROM pending WHERE id NOT IN (SELECT id FROM pending ORDER BY id DESC LIMIT 100)");
    }

    synchronized Pending takeLatestEligible(long now) {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try(Cursor c=db.rawQuery("SELECT id,cycle_end,features,predicted,signal FROM pending WHERE cycle_end<=? ORDER BY cycle_end DESC LIMIT 1",
                new String[]{String.valueOf(now)})) {
            if(!c.moveToFirst()) { db.setTransactionSuccessful(); return null; }
            long id=c.getLong(0),end=c.getLong(1);
            double[] f=unpack(c.getString(2));
            double predicted=c.getDouble(3);
            boolean signal=c.getInt(4)==1;
            // Keep the latest completed cycle only; this matches the single-label UI.
            db.delete("pending","cycle_end<=?",new String[]{String.valueOf(now)});
            db.setTransactionSuccessful();
            return f==null?null:new Pending(id,end,f,predicted,signal);
        } finally { db.endTransaction(); }
    }

    synchronized boolean addVisualHistory(double[] features,int label,int intervalSeconds) {
        String packed=pack(features);
        if(packed==null || (label!=0 && label!=1)) return false;
        SQLiteDatabase db=getWritableDatabase();
        try(Cursor c=db.rawQuery("SELECT 1 FROM samples WHERE source='visual' AND features=? AND label=? AND interval_seconds=? LIMIT 1",
                new String[]{packed,String.valueOf(label),String.valueOf(intervalSeconds)})) {
            if(c.moveToFirst()) return false;
        }
        ContentValues v=new ContentValues();
        v.put("created_at",System.currentTimeMillis()); v.put("features",packed);
        v.put("label",label); v.put("predicted",0.5); v.put("signal",0);
        v.put("interval_seconds",intervalSeconds); v.put("source","visual");
        db.insertOrThrow("samples",null,v);
        db.execSQL("DELETE FROM samples WHERE source='visual' AND id NOT IN "+
            "(SELECT id FROM samples WHERE source='visual' ORDER BY id DESC LIMIT ?)",
            new Object[]{MAX_VISUAL_SAMPLES});
        return true;
    }

    synchronized void add(double[] features,int label,double predicted,boolean signal,int intervalSeconds) {
        String packed=pack(features);
        if(packed==null || (label!=0 && label!=1) ||
                Double.isNaN(predicted) || Double.isInfinite(predicted)) return;
        ContentValues v=new ContentValues();
        v.put("created_at",System.currentTimeMillis());
        v.put("features",packed);
        v.put("label",label);
        v.put("predicted",Math.max(0,Math.min(1,predicted)));
        v.put("signal",signal?1:0);
        v.put("interval_seconds",intervalSeconds);
        SQLiteDatabase db=getWritableDatabase();
        db.insert("samples",null,v);
        db.execSQL("DELETE FROM samples WHERE source!='visual' AND id NOT IN "+
            "(SELECT id FROM samples WHERE source!='visual' ORDER BY id DESC LIMIT ?)",
            new Object[]{MAX_MANUAL_SAMPLES});
    }

    synchronized List<Sample> all() {
        List<Sample> out=new ArrayList<>();
        String sql="SELECT features,label FROM (SELECT id,features,label FROM samples WHERE source!='visual' ORDER BY id DESC LIMIT "+
            MAX_TRAINING_SAMPLES+") ORDER BY id ASC";
        try(Cursor c=getReadableDatabase().rawQuery(sql,null)) {
            while(c.moveToNext()) {
                double[] f=unpack(c.getString(0));
                int label=c.getInt(1);
                if(f!=null && (label==0||label==1)) out.add(new Sample(f,label));
            }
        }
        return out;
    }

    synchronized Stats stats() {
        Stats s=new Stats();
        String sql="SELECT COUNT(*), SUM(CASE WHEN label=1 THEN 1 ELSE 0 END), SUM(CASE WHEN label=0 THEN 1 ELSE 0 END), "+
            "SUM(CASE WHEN signal=1 THEN 1 ELSE 0 END), "+
            "SUM(CASE WHEN signal=1 AND ((predicted>=0.5 AND label=1) OR (predicted<0.5 AND label=0)) THEN 1 ELSE 0 END), "+
            "AVG(CASE WHEN signal=1 THEN (predicted-label)*(predicted-label) ELSE NULL END) FROM samples WHERE source!='visual'";
        try(Cursor c=getReadableDatabase().rawQuery(sql,null)) {
            if(c.moveToFirst()) {
                s.total=c.getInt(0); s.up=c.getInt(1); s.down=c.getInt(2);
                s.predictions=c.getInt(3); s.correct=c.getInt(4);
                s.brier=c.isNull(5)?0:c.getDouble(5);
                s.accuracy=s.predictions==0?0:(double)s.correct/s.predictions;
            }
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM samples WHERE source='visual'",null)) {
            if(c.moveToFirst()) s.visual=c.getInt(0);
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM pending",null)) {
            if(c.moveToFirst()) s.pending=c.getInt(0);
        }
        return s;
    }

    synchronized String exportCsv() {
        StringBuilder out=new StringBuilder("created_at,features,label,predicted,signal,interval_seconds,source\n");
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT created_at,features,label,predicted,signal,interval_seconds,source FROM samples ORDER BY id ASC",null)) {
            while(c.moveToNext()) {
                out.append(c.getLong(0)).append(",\"").append(c.getString(1)).append("\",")
                   .append(c.getInt(2)).append(",").append(c.getDouble(3)).append(",")
                   .append(c.getInt(4)).append(",").append(c.getInt(5)).append(",").append(c.getString(6)).append("\n");
            }
        }
        return out.toString();
    }
}
