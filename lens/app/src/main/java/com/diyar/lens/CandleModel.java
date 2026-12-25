package com.diyar.lens;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.List;
import java.util.Locale;

final class CandleModel {
    static final class Prediction {
        final boolean ready;
        final double pUp;
        final int samples;
        final String label;
        Prediction(boolean ready,double pUp,int samples,String label) {
            this.ready=ready; this.pUp=pUp; this.samples=samples; this.label=label;
        }
    }

    private static final String PREFS="lens_model";
    private static final String WEIGHTS="weights";
    private static final String READY="ready";
    private static final String COUNT="count";
    private CandleModel() {}

    static Prediction predict(Context context,double[] features,int thresholdPercent) {
        SharedPreferences p=context.getSharedPreferences(PREFS,0);
        int count=p.getInt(COUNT,0);
        if(!p.getBoolean(READY,false) || count<30) {
            return new Prediction(false,0,count,"COLLECTING");
        }
        double[] w=readWeights(p);
        if(w==null) return new Prediction(false,0,count,"COLLECTING");
        double z=w[0];
        for(int i=0;i<8;i++) z+=w[i+1]*features[i];
        double pUp=1.0/(1.0+Math.exp(-Math.max(-25,Math.min(25,z))));
        double threshold=Math.max(55,Math.min(90,thresholdPercent))/100.0;
        String label=pUp>=threshold ? "UP" : (pUp<=1.0-threshold ? "DOWN" : "WAIT");
        return new Prediction(true,pUp,count,label);
    }

    static int train(Context context) {
        LearningStore store=new LearningStore(context);
        List<LearningStore.Sample> rows=store.all();
        store.close();
        int up=0,down=0;
        for(LearningStore.Sample s:rows) { if(s.label==1) up++; else down++; }
        if(rows.size()<100 || up<30 || down<30) {
            SharedPreferences p=context.getSharedPreferences(PREFS,0);
            p.edit().putBoolean(READY,false).putInt(COUNT,rows.size()).apply();
            return rows.size();
        }
        double[] w=new double[9];
        final double rate=0.07;
        for(int epoch=0;epoch<450;epoch++) {
            double[] gradient=new double[9];
            for(LearningStore.Sample row:rows) {
                double z=w[0];
                for(int j=0;j<8;j++) z+=w[j+1]*row.features[j];
                double predicted=1.0/(1.0+Math.exp(-Math.max(-25,Math.min(25,z))));
                double error=predicted-row.label;
                gradient[0]+=error;
                for(int j=0;j<8;j++) gradient[j+1]+=error*row.features[j];
            }
            for(int j=0;j<9;j++) {
                double regularization=(j==0?0.0:0.001*w[j]);
                w[j]-=rate*(gradient[j]/rows.size()+regularization);
            }
        }
        StringBuilder packed=new StringBuilder();
        for(int i=0;i<w.length;i++) {
            if(i>0) packed.append(',');
            packed.append(String.format(Locale.US,"%.9f",w[i]));
        }
        context.getSharedPreferences(PREFS,0).edit()
            .putString(WEIGHTS,packed.toString()).putBoolean(READY,true)
            .putInt(COUNT,rows.size()).apply();
        return rows.size();
    }

    private static double[] readWeights(SharedPreferences p) {
        String raw=p.getString(WEIGHTS,"");
        String[] parts=raw.split(",");
        if(parts.length!=9) return null;
        double[] w=new double[9];
        try { for(int i=0;i<9;i++) w[i]=Double.parseDouble(parts[i]); }
        catch(NumberFormatException e) { return null; }
        return w;
    }
}
