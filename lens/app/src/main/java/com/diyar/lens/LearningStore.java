package com.diyar.lens;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

final class LearningStore extends SQLiteOpenHelper {
    static final class Sample {
        final double[] features;
        final int label;
        Sample(double[] features,int label) { this.features=features; this.label=label; }
    }

    static final class Pending {
        final long id,cycleEnd;
        final double[] features;
        final double predicted;
        final boolean signal;
        final int intervalSeconds;
        Pending(long id,long cycleEnd,double[] features,double predicted,boolean signal,int intervalSeconds) {
            this.id=id; this.cycleEnd=cycleEnd; this.features=features;
            this.predicted=predicted; this.signal=signal; this.intervalSeconds=intervalSeconds;
        }
    }

    static final class Stats {
        int total,up,down,pending,predictions,correct,visual,automatic,automaticUp,automaticDown;
        int trainingTotal,trainingUp,trainingDown;
        double accuracy,brier;
    }

    static final class LiveBiasStats {
        int total, labeled, manualLabels, visualEstimateLabels;
    }

    private static final int DATABASE_VERSION=5;
    private static final int MAX_MANUAL_SAMPLES=4000;
    private static final int MAX_VISUAL_SAMPLES=1000;
    private static final int MAX_TRAINING_SAMPLES=2000;

    LearningStore(Context context) {
        super(context,"quotex_lens_learning.db",null,DATABASE_VERSION);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE samples (id INTEGER PRIMARY KEY AUTOINCREMENT, created_at INTEGER NOT NULL, features TEXT NOT NULL, label INTEGER NOT NULL, predicted REAL NOT NULL, signal INTEGER NOT NULL, interval_seconds INTEGER NOT NULL, source TEXT NOT NULL DEFAULT 'manual')");
        db.execSQL("CREATE TABLE pending (id INTEGER PRIMARY KEY AUTOINCREMENT, created_at INTEGER NOT NULL, cycle_end INTEGER NOT NULL, features TEXT NOT NULL, predicted REAL NOT NULL, signal INTEGER NOT NULL, interval_seconds INTEGER NOT NULL DEFAULT 10)");
        db.execSQL("CREATE INDEX idx_pending_cycle_end ON pending(cycle_end)");
        db.execSQL("CREATE INDEX idx_samples_created_at ON samples(created_at)");
        db.execSQL("CREATE INDEX idx_samples_source ON samples(source)");
        db.execSQL("CREATE TABLE live_bias_snapshots (id INTEGER PRIMARY KEY AUTOINCREMENT, created_at INTEGER NOT NULL, cycle_end INTEGER NOT NULL UNIQUE, interval_seconds INTEGER NOT NULL, features TEXT NOT NULL, last_candle TEXT NOT NULL, trend_direction TEXT NOT NULL, strength_index INTEGER NOT NULL, score REAL NOT NULL, quality REAL NOT NULL, stability REAL NOT NULL, candle_count INTEGER NOT NULL, outcome_label INTEGER, label_source TEXT)");
        db.execSQL("CREATE INDEX idx_live_bias_created_at ON live_bias_snapshots(created_at)");
    }

    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {
        if(oldVersion<3)
            db.execSQL("ALTER TABLE samples ADD COLUMN source TEXT NOT NULL DEFAULT 'manual'");
        if(oldVersion<2) {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_pending_cycle_end ON pending(cycle_end)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_samples_created_at ON samples(created_at)");
        }
        if(oldVersion<4) {
            db.execSQL("ALTER TABLE pending ADD COLUMN interval_seconds INTEGER NOT NULL DEFAULT 10");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_samples_source ON samples(source)");
        }
        if(oldVersion<5) {
        db.execSQL("CREATE TABLE live_bias_snapshots (id INTEGER PRIMARY KEY AUTOINCREMENT, created_at INTEGER NOT NULL, cycle_end INTEGER NOT NULL UNIQUE, interval_seconds INTEGER NOT NULL, features TEXT NOT NULL, last_candle TEXT NOT NULL, trend_direction TEXT NOT NULL, strength_index INTEGER NOT NULL, score REAL NOT NULL, quality REAL NOT NULL, stability REAL NOT NULL, candle_count INTEGER NOT NULL, outcome_label INTEGER, label_source TEXT)");
        db.execSQL("CREATE INDEX idx_live_bias_created_at ON live_bias_snapshots(created_at)");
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

    synchronized void addPending(double[] features,double predicted,boolean signal,long cycleEnd,int intervalSeconds) {
        String packed=pack(features);
        if(packed==null || Double.isNaN(predicted) || Double.isInfinite(predicted)) return;
        SQLiteDatabase db=getWritableDatabase();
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
        values.put("interval_seconds",Math.max(5,Math.min(300,intervalSeconds)));
        db.insert("pending",null,values);
        db.execSQL("DELETE FROM pending WHERE created_at < ?",new Object[]{System.currentTimeMillis()-86400000L});
        db.execSQL("DELETE FROM pending WHERE id NOT IN (SELECT id FROM pending ORDER BY id DESC LIMIT 100)");
    }

    /** Returns one due forecast only. If several cycles were missed, they are discarded
     * rather than assigning the same current candle to multiple old forecasts. */
    synchronized Pending peekSingleEligible(long settledThrough) {
        SQLiteDatabase db=getWritableDatabase();
        Pending found=null;
        boolean multiple=false;
        try(Cursor c=db.rawQuery("SELECT id,cycle_end,features,predicted,signal,interval_seconds FROM pending WHERE cycle_end<=? ORDER BY cycle_end ASC LIMIT 2",
                new String[]{String.valueOf(settledThrough)})) {
            if(c.moveToFirst()) {
                double[] f=unpack(c.getString(2));
                if(f!=null) found=new Pending(c.getLong(0),c.getLong(1),f,c.getDouble(3),c.getInt(4)==1,c.getInt(5));
                multiple=c.moveToNext();
            }
        }
        if(multiple) {
            db.delete("pending","cycle_end<=?",new String[]{String.valueOf(settledThrough)});
            return null;
        }
        return found;
    }

    /** Saves an automatically observed visual outcome and consumes exactly its pending forecast atomically. */
    synchronized boolean completeAutoOutcome(Pending pending,int label) {
        if(pending==null || (label!=0 && label!=1)) return false;
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            String features=null;
            double predicted=0.5;
            int signal=0,seconds=pending.intervalSeconds;
            try(Cursor c=db.rawQuery("SELECT features,predicted,signal,interval_seconds FROM pending WHERE id=?",
                    new String[]{String.valueOf(pending.id)})) {
                if(!c.moveToFirst()) return false;
                features=c.getString(0);
                predicted=c.getDouble(1);
                signal=c.getInt(2);
                seconds=c.getInt(3);
            }
            if(unpack(features)==null) return false;
            ContentValues row=new ContentValues();
            row.put("created_at",System.currentTimeMillis());
            row.put("features",features);
            row.put("label",label);
            row.put("predicted",predicted);
            row.put("signal",signal);
            row.put("interval_seconds",seconds);
            row.put("source","auto");
            db.insertOrThrow("samples",null,row);
            db.delete("pending","id=?",new String[]{String.valueOf(pending.id)});
            db.execSQL("DELETE FROM samples WHERE source='auto' AND id NOT IN "+
                "(SELECT id FROM samples WHERE source='auto' ORDER BY id DESC LIMIT ?)",
                new Object[]{MAX_MANUAL_SAMPLES});
            db.setTransactionSuccessful();
            return true;
        } finally {
            db.endTransaction();
        }
    }

    synchronized Pending takeLatestEligible(long now) {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            Pending pending=null;
            try(Cursor c=db.rawQuery("SELECT id,cycle_end,features,predicted,signal,interval_seconds FROM pending WHERE cycle_end<=? ORDER BY cycle_end DESC LIMIT 1",
                    new String[]{String.valueOf(now)})) {
                if(c.moveToFirst()) {
                    double[] f=unpack(c.getString(2));
                    if(f!=null) pending=new Pending(c.getLong(0),c.getLong(1),f,c.getDouble(3),c.getInt(4)==1,c.getInt(5));
                }
            }
            if(pending!=null) db.delete("pending","id=?",new String[]{String.valueOf(pending.id)});
            db.setTransactionSuccessful();
            return pending;
        } finally {
            db.endTransaction();
        }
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
        v.put("source","manual");
        SQLiteDatabase db=getWritableDatabase();
        db.insert("samples",null,v);
        db.execSQL("DELETE FROM samples WHERE source='manual' AND id NOT IN "+
            "(SELECT id FROM samples WHERE source='manual' ORDER BY id DESC LIMIT ?)",
            new Object[]{MAX_MANUAL_SAMPLES});
    }

    synchronized List<Sample> all() {
        List<Sample> out=new ArrayList<>();
        String sql="SELECT features,label,source FROM (SELECT id,features,label,source FROM samples WHERE source IN ('manual','auto') ORDER BY id DESC LIMIT "+
            MAX_TRAINING_SAMPLES+") ORDER BY id ASC";
        try(Cursor c=getReadableDatabase().rawQuery(sql,null)) {
            while(c.moveToNext()) {
                if(!TrainingSourcePolicy.isEligibleForTraining(c.getString(2))) continue;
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
            "AVG(CASE WHEN signal=1 THEN (predicted-label)*(predicted-label) ELSE NULL END) FROM samples WHERE source='manual'";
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
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT COUNT(*), SUM(CASE WHEN label=1 THEN 1 ELSE 0 END), SUM(CASE WHEN label=0 THEN 1 ELSE 0 END) "+
                "FROM samples WHERE source='auto'",null)) {
            if(c.moveToFirst()) {
                s.automatic=c.getInt(0);
                s.automaticUp=c.isNull(1)?0:c.getInt(1);
                s.automaticDown=c.isNull(2)?0:c.getInt(2);
            }
        }
        String trainingSql="SELECT COUNT(*), SUM(CASE WHEN label=1 THEN 1 ELSE 0 END), "+
            "SUM(CASE WHEN label=0 THEN 1 ELSE 0 END) FROM "+
            "(SELECT label FROM samples WHERE source IN ('manual','auto') ORDER BY id DESC LIMIT "+MAX_TRAINING_SAMPLES+")";
        try(Cursor c=getReadableDatabase().rawQuery(trainingSql,null)) {
            if(c.moveToFirst()) {
                s.trainingTotal=c.getInt(0);
                s.trainingUp=c.isNull(1)?0:c.getInt(1);
                s.trainingDown=c.isNull(2)?0:c.getInt(2);
            }
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM pending",null)) {
            if(c.moveToFirst()) s.pending=c.getInt(0);
        }
        return s;
    }


    /** Imports only completed training labels from this app's CSV export.
     * Weak historical visual rows remain excluded from model training. */
    synchronized int importExportCsv(InputStream input) throws IOException {
        if(input==null) throw new IOException("Missing CSV stream");
        SQLiteDatabase db=getWritableDatabase();
        int imported=0;
        db.beginTransaction();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))) {
            String line=reader.readLine(); // header
            while((line=reader.readLine())!=null) {
                try {
                    int firstComma=line.indexOf(',');
                    if(firstComma<=0) continue;
                    long createdAt=Long.parseLong(line.substring(0,firstComma).trim());
                    int quoteStart=firstComma+1;
                    while(quoteStart<line.length() && Character.isWhitespace(line.charAt(quoteStart))) quoteStart++;
                    if(quoteStart>=line.length() || line.charAt(quoteStart)!='"') continue;
                    int quoteEnd=line.indexOf('"',quoteStart+1);
                    if(quoteEnd<0) continue;
                    String packed=line.substring(quoteStart+1,quoteEnd);
                    String tail=line.substring(quoteEnd+1);
                    if(tail.startsWith(",")) tail=tail.substring(1);
                    String[] fields=tail.split(",",-1);
                    if(fields.length<4 || unpack(packed)==null) continue;
                    int label=Integer.parseInt(fields[0].trim());
                    double predicted=Double.parseDouble(fields[1].trim());
                    int signal=Integer.parseInt(fields[2].trim());
                    int seconds=Integer.parseInt(fields[3].trim());
                    String source=fields.length>=5?fields[4].trim():"manual";
                    if((label!=0 && label!=1) || Double.isNaN(predicted) || Double.isInfinite(predicted) ||
                            (signal!=0 && signal!=1) || (!"manual".equals(source) && !"auto".equals(source))) continue;
                    if(seconds<5 || seconds>300) seconds=10;
                    try(Cursor duplicate=db.rawQuery(
                            "SELECT 1 FROM samples WHERE created_at=? AND features=? AND label=? AND source=? LIMIT 1",
                            new String[]{String.valueOf(createdAt),packed,String.valueOf(label),source})) {
                        if(duplicate.moveToFirst()) continue;
                    }
                    ContentValues row=new ContentValues();
                    row.put("created_at",createdAt);
                    row.put("features",packed);
                    row.put("label",label);
                    row.put("predicted",Math.max(0,Math.min(1,predicted)));
                    row.put("signal",signal);
                    row.put("interval_seconds",seconds);
                    row.put("source",source);
                    if(db.insert("samples",null,row)!=-1) imported++;
                } catch(RuntimeException ignored) {
                    // Ignore malformed rows without aborting valid rows in the file.
                }
            }
            db.execSQL("DELETE FROM samples WHERE source='manual' AND id NOT IN "+
                "(SELECT id FROM samples WHERE source='manual' ORDER BY id DESC LIMIT ?)",
                new Object[]{MAX_MANUAL_SAMPLES});
            db.execSQL("DELETE FROM samples WHERE source='auto' AND id NOT IN "+
                "(SELECT id FROM samples WHERE source='auto' ORDER BY id DESC LIMIT ?)",
                new Object[]{MAX_MANUAL_SAMPLES});
            db.setTransactionSuccessful();
            return imported;
        } finally {
            db.endTransaction();
        }
    }


    /** Saves one fresh pre-cycle screen snapshot. It is not a broker OHLC record. */
    synchronized boolean addLiveBiasSnapshot(long cycleEnd,double[] features,String lastCandle,
            String trendDirection,int strengthIndex,double score,double quality,double stability,
            int candleCount,int intervalSeconds) {
        String packed=pack(features);
        if(packed==null || !Double.isFinite(score) || !Double.isFinite(quality) ||
                !Double.isFinite(stability)) return false;
        if(!"UP".equals(lastCandle) && !"DOWN".equals(lastCandle) && !"WAIT".equals(lastCandle)) return false;
        if(!"UP".equals(trendDirection) && !"DOWN".equals(trendDirection) && !"WAIT".equals(trendDirection)) return false;
        ContentValues row=new ContentValues();
        row.put("created_at",System.currentTimeMillis());
        row.put("cycle_end",cycleEnd);
        row.put("interval_seconds",Math.max(5,Math.min(300,intervalSeconds)));
        row.put("features",packed);
        row.put("last_candle",lastCandle);
        row.put("trend_direction",trendDirection);
        row.put("strength_index",Math.max(0,Math.min(100,strengthIndex)));
        row.put("score",score);
        row.put("quality",Math.max(0,Math.min(1,quality)));
        row.put("stability",Math.max(0,Math.min(1,stability)));
        row.put("candle_count",Math.max(0,candleCount));
        SQLiteDatabase db=getWritableDatabase();
        long inserted=db.insertWithOnConflict("live_bias_snapshots",null,row,SQLiteDatabase.CONFLICT_IGNORE);
        db.execSQL("DELETE FROM live_bias_snapshots WHERE id NOT IN "+
            "(SELECT id FROM live_bias_snapshots ORDER BY id DESC LIMIT 5000)");
        return inserted!=-1L;
    }

    /** Attaches the later outcome to its pre-cycle snapshot and preserves label provenance. */
    synchronized boolean labelLiveBiasSnapshot(long cycleEnd,int label,String labelSource) {
        if((label!=0 && label!=1) ||
                (!"manual".equals(labelSource) && !"visual_auto".equals(labelSource))) return false;
        ContentValues values=new ContentValues();
        values.put("outcome_label",label);
        values.put("label_source",labelSource);
        int changed=getWritableDatabase().update("live_bias_snapshots",values,
            "cycle_end=? AND outcome_label IS NULL",new String[]{String.valueOf(cycleEnd)});
        return changed>0;
    }

    synchronized LiveBiasStats liveBiasStats() {
        LiveBiasStats stats=new LiveBiasStats();
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT COUNT(*), SUM(CASE WHEN outcome_label IS NOT NULL THEN 1 ELSE 0 END), "+
                "SUM(CASE WHEN label_source='manual' THEN 1 ELSE 0 END), "+
                "SUM(CASE WHEN label_source='visual_auto' THEN 1 ELSE 0 END) FROM live_bias_snapshots",null)) {
            if(c.moveToFirst()) {
                stats.total=c.getInt(0);
                stats.labeled=c.getInt(1);
                stats.manualLabels=c.getInt(2);
                stats.visualEstimateLabels=c.getInt(3);
            }
        }
        return stats;
    }

    synchronized String exportLiveBiasCsv() {
        StringBuilder out=new StringBuilder(
            "created_at,cycle_end,interval_seconds,last_candle_direction,trend_direction,strength_index,score,quality,stability,candle_count,features,outcome_label,label_source\n");
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT created_at,cycle_end,interval_seconds,last_candle,trend_direction,strength_index,score,quality,stability,candle_count,features,outcome_label,label_source "+
                "FROM live_bias_snapshots ORDER BY id ASC",null)) {
            while(c.moveToNext()) {
                out.append(c.getLong(0)).append(',').append(c.getLong(1)).append(',')
                   .append(c.getInt(2)).append(',').append(c.getString(3)).append(',')
                   .append(c.getString(4)).append(',').append(c.getInt(5)).append(',')
                   .append(String.format(Locale.US,"%.7f",c.getDouble(6))).append(',')
                   .append(String.format(Locale.US,"%.7f",c.getDouble(7))).append(',')
                   .append(String.format(Locale.US,"%.7f",c.getDouble(8))).append(',')
                   .append(c.getInt(9)).append(",\"").append(c.getString(10)).append("\",");
                if(c.isNull(11)) out.append(',');
                else out.append(c.getInt(11)).append(',');
                if(!c.isNull(12)) out.append(c.getString(12));
                out.append('\n');
            }
        }
        return out.toString();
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
