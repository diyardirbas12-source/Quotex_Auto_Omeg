package com.diyar.lens;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Small, local logistic-regression model. It trains from completed manual labels
 * and high-quality automatic visual outcome estimates. It excludes weak historical
 * pseudo-labels and issues no direction unless the balanced sample and holdout gates pass.
 * Automatic labels are still visual estimates, not broker-verified OHLC.
 */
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
    private static final int FEATURE_COUNT=8;
    private static final int MODEL_VERSION=6;
    private static final int MIN_TOTAL=650;
    private static final int MIN_PER_CLASS=150;
    private CandleModel() {}

    static Prediction predict(Context context,double[] features,int thresholdPercent) {
        SharedPreferences p=context.getSharedPreferences(PREFS,0);
        int count=p.getInt(COUNT,0);
        if(p.getInt("model_version",0)<MODEL_VERSION) {
            LearningStore store=new LearningStore(context);
            try { count=store.stats().trainingTotal; }
            finally { store.close(); }
            p.edit().putBoolean(READY,false).putBoolean("validation_qualified",false)
                .remove(WEIGHTS).putInt(COUNT,count).putInt("model_version",MODEL_VERSION)
                .putBoolean("validation_available",false).apply();
            return new Prediction(false,0.5,count,count<MIN_TOTAL?"COLLECTING":"NOT_VALIDATED");
        }
        if(features==null || features.length!=FEATURE_COUNT || !validFeatures(features) ||
                p.getInt("model_version",0)<MODEL_VERSION || count<MIN_TOTAL) {
            return new Prediction(false,0.5,count,"COLLECTING");
        }
        if(!p.getBoolean(READY,false) || !p.getBoolean("validation_qualified",false)) {
            return new Prediction(false,0.5,count,"NOT_VALIDATED");
        }
        double[] w=readWeights(p);
        if(w==null || !validFeatures(features)) {
            return new Prediction(false,0.5,count,"COLLECTING");
        }
        double pUp=probability(w,features);
        double threshold=Math.max(55,Math.min(90,thresholdPercent))/100.0;
        String label=pUp>=threshold?"UP":(pUp<=1.0-threshold?"DOWN":"WAIT");
        return new Prediction(true,pUp,count,label);
    }

    static int train(Context context) {
        LearningStore store=new LearningStore(context);
        List<LearningStore.Sample> rows;
        try { rows=store.all(); }
        finally { store.close(); }
        int up=0,down=0;
        for(LearningStore.Sample s:rows) {
            if(s.label==1) up++;
            else if(s.label==0) down++;
        }

        SharedPreferences prefs=context.getSharedPreferences(PREFS,0);
        if(rows.size()<MIN_TOTAL || up<MIN_PER_CLASS || down<MIN_PER_CLASS) {
            prefs.edit().putBoolean(READY,false).putBoolean("validation_qualified",false)
                .remove(WEIGHTS).putInt(COUNT,rows.size()).putBoolean("validation_available",false)
                .putInt("model_version",MODEL_VERSION).apply();
            return rows.size();
        }

        // Chronological holdout: the final fifth is never used to fit the
        // validation model. This is more informative than scoring training data.
        int split=Math.max(16,(int)Math.floor(rows.size()*0.8));
        // Purge eight observations on both sides: adjacent screen features share most of their candle history.
        List<LearningStore.Sample> training=new ArrayList<>(rows.subList(0,split-8));
        List<LearningStore.Sample> holdout=new ArrayList<>(rows.subList(Math.min(rows.size(),split+8),rows.size()));
        double[] validationWeights=fit(training);
        int holdoutUp=0,holdoutDown=0;
        for(LearningStore.Sample s:holdout) {
            if(s.label==1) holdoutUp++; else holdoutDown++;
        }
        boolean validationAvailable=validationWeights!=null && holdout.size()>=100 &&
            holdoutUp>=25 && holdoutDown>=25;
        if(validationAvailable) {
            int correct=0,baseline=Math.max(holdoutUp,holdoutDown);
            double brier=0;
            for(LearningStore.Sample s:holdout) {
                double probability=probability(validationWeights,s.features);
                int predicted=probability>=0.5?1:0;
                if(predicted==s.label) correct++;
                double error=probability-s.label;
                brier+=error*error;
            }
            double accuracy=(double)correct/holdout.size();
            double majorityBaseline=(double)baseline/holdout.size();
            double brierScore=brier/holdout.size();
            double wilsonLower=wilsonLowerBound(correct,holdout.size());
            boolean qualified=passesHoldout(holdout.size(),correct,holdoutUp,holdoutDown,brierScore);
            prefs.edit()
                .putBoolean("validation_available",true)
                .putBoolean("validation_qualified",qualified)
                .putInt("validation_count",holdout.size())
                .putInt("validation_correct",correct)
                .putFloat("validation_accuracy",(float)accuracy)
                .putFloat("validation_brier",(float)brierScore)
                .putFloat("validation_baseline",(float)majorityBaseline)
                .putFloat("validation_wilson_lower",(float)wilsonLower)
                .apply();
        } else {
            prefs.edit().putBoolean("validation_available",false).putBoolean("validation_qualified",false)
                .putInt("validation_count",holdout.size()).apply();
        }

        // Production model is fitted on all available samples after evaluation.
        if(!validationAvailable || !prefs.getBoolean("validation_qualified",false)) {
            prefs.edit().putBoolean(READY,false).putBoolean("validation_qualified",false)
                .remove(WEIGHTS).putInt("model_version",MODEL_VERSION).apply();
            return rows.size();
        }
        double[] productionWeights=fit(rows);
        if(productionWeights==null) {
            prefs.edit().putBoolean(READY,false).putBoolean("validation_qualified",false).remove(WEIGHTS).apply();
            return rows.size();
        }
        StringBuilder packed=new StringBuilder();
        for(int i=0;i<productionWeights.length;i++) {
            if(i>0) packed.append(',');
            packed.append(String.format(Locale.US,"%.10f",productionWeights[i]));
        }
        prefs.edit().putString(WEIGHTS,packed.toString())
            .putBoolean(READY,true).putBoolean("validation_qualified",true).putInt(COUNT,rows.size())
            .putInt("model_version",MODEL_VERSION).apply();
        return rows.size();
    }

    private static int storeVisualCount(Context context) {
        LearningStore store=new LearningStore(context);
        try { return store.stats().visual; } finally { store.close(); }
    }


    static double wilsonLowerBound(int correct,int total) {
        if(total<=0 || correct<0 || correct>total) return 0.0;
        double z=1.96,z2=z*z,n=total,p=(double)correct/n;
        double denominator=1.0+z2/n;
        double center=p+z2/(2.0*n);
        double radius=z*Math.sqrt((p*(1.0-p)/n)+(z2/(4.0*n*n)));
        return (center-radius)/denominator;
    }

    static boolean passesHoldout(int total,int correct,int up,int down,double brier) {
        if(total<100 || up<25 || down<25 || up+down!=total ||
                correct<0 || correct>total || Double.isNaN(brier) || Double.isInfinite(brier))
            return false;
        double accuracy=(double)correct/total;
        double baseline=(double)Math.max(up,down)/total;
        return accuracy>baseline && brier<0.25 &&
            wilsonLowerBound(correct,total)>baseline;
    }

    private static double[] fit(List<LearningStore.Sample> rows) {
        if(rows==null || rows.size()<20) return null;
        int up=0,down=0;
        for(LearningStore.Sample s:rows) {
            if(s.label==1) up++;
            else if(s.label==0) down++;
        }
        if(up<10 || down<10) return null;
        double upWeight=rows.size()/(2.0*up);
        double downWeight=rows.size()/(2.0*down);
        double[] w=new double[FEATURE_COUNT+1];
        double learningRate=0.035;

        for(int epoch=0;epoch<700;epoch++) {
            double[] gradient=new double[w.length];
            for(LearningStore.Sample row:rows) {
                if(!validFeatures(row.features)) continue;
                double predicted=probability(w,row.features);
                double error=(predicted-row.label)*(row.label==1?upWeight:downWeight);
                gradient[0]+=error;
                for(int j=0;j<FEATURE_COUNT;j++) gradient[j+1]+=error*row.features[j];
            }
            double largest=0;
            for(int j=0;j<w.length;j++) {
                double regularization=j==0?0.0:0.012*w[j];
                double g=gradient[j]/rows.size()+regularization;
                w[j]-=learningRate*g;
                largest=Math.max(largest,Math.abs(g));
            }
            if(largest<0.00005) break;
        }
        for(double value:w) if(Double.isNaN(value)||Double.isInfinite(value)) return null;
        return w;
    }

    private static double probability(double[] weights,double[] features) {
        double z=weights[0];
        for(int i=0;i<FEATURE_COUNT;i++) z+=weights[i+1]*features[i];
        z=Math.max(-20,Math.min(20,z));
        return 1.0/(1.0+Math.exp(-z));
    }

    private static boolean validFeatures(double[] features) {
        if(features==null || features.length!=FEATURE_COUNT) return false;
        for(double f:features) if(Double.isNaN(f)||Double.isInfinite(f)) return false;
        return true;
    }

    private static double[] readWeights(SharedPreferences p) {
        String raw=p.getString(WEIGHTS,"");
        String[] parts=raw.split(",");
        if(parts.length!=FEATURE_COUNT+1) return null;
        double[] w=new double[FEATURE_COUNT+1];
        try {
            for(int i=0;i<w.length;i++) w[i]=Double.parseDouble(parts[i]);
        } catch(NumberFormatException e) { return null; }
        for(double value:w) if(Double.isNaN(value)||Double.isInfinite(value)) return null;
        return w;
    }
}
