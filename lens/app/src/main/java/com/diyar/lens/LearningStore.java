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
        final double[] features;
        final int label;
        Sample(double[] features,int label) { this.features=features; this.label=label; }
    }
    static final class Stats {
        int total, up, down;
    }

    LearningStore(Context context) { super(context,"quotex_lens_learning.db",null,1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE samples (id INTEGER PRIMARY KEY AUTOINCREMENT, created_at INTEGER NOT NULL, features TEXT NOT NULL, label INTEGER NOT NULL, predicted REAL NOT NULL, interval_seconds INTEGER NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {}

    synchronized void add(double[] features,int label,double predicted,int intervalSeconds) {
        if(features==null || features.length!=8 || (label!=0 && label!=1)) return;
        StringBuilder csv=new StringBuilder();
        for(int i=0;i<features.length;i++) {
            if(i>0) csv.append(',');
            csv.append(String.format(Locale.US,"%.7f",features[i]));
        }
        ContentValues values=new ContentValues();
        values.put("created_at",System.currentTimeMillis());
        values.put("features",csv.toString());
        values.put("label",label);
        values.put("predicted",predicted);
        values.put("interval_seconds",intervalSeconds);
        getWritableDatabase().insert("samples",null,values);
    }

    synchronized List<Sample> all() {
        List<Sample> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT features,label FROM samples ORDER BY id ASC",null)) {
            while(c.moveToNext()) {
                String[] parts=c.getString(0).split(",");
                if(parts.length!=8) continue;
                double[] f=new double[8];
                try {
                    for(int i=0;i<8;i++) f[i]=Double.parseDouble(parts[i]);
                    out.add(new Sample(f,c.getInt(1)));
                } catch(NumberFormatException ignored) {}
            }
        }
        return out;
    }

    synchronized Stats stats() {
        Stats s=new Stats();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*), SUM(CASE WHEN label=1 THEN 1 ELSE 0 END), SUM(CASE WHEN label=0 THEN 1 ELSE 0 END) FROM samples",null)) {
            if(c.moveToFirst()) { s.total=c.getInt(0); s.up=c.getInt(1); s.down=c.getInt(2); }
        }
        return s;
    }

    synchronized String exportCsv() {
        StringBuilder out=new StringBuilder("created_at,features,label,predicted,interval_seconds\n");
        try(Cursor c=getReadableDatabase().rawQuery("SELECT created_at,features,label,predicted,interval_seconds FROM samples ORDER BY id ASC",null)) {
            while(c.moveToNext()) {
                out.append(c.getLong(0)).append(",\"").append(c.getString(1)).append("\",")
                   .append(c.getInt(2)).append(",").append(c.getDouble(3)).append(",").append(c.getInt(4)).append("\n");
            }
        }
        return out.toString();
    }
}
