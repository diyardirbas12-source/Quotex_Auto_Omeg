package com.diyar.lens;

import java.util.ArrayList;
import java.util.List;

/** Weak labels from visible historical candle colours. Not broker-verified prices.
 * The two rightmost groups are excluded because they may be forming or unstable.
 * Features end BEFORE the target group; never include the target in its inputs.
 */
final class VisualHistory {
    static final class Example {
        final double[] features;
        final int label;
        Example(double[] features,int label) { this.features=features; this.label=label; }
    }
    static List<Example> extract(List<CandleAnalyzer.Candle> candles,int top,int bottom) {
        List<Example> out=new ArrayList<>();
        if(candles==null || bottom<=top) return out;
        int end=candles.size()-2;
        for(int target=Math.max(4,end-12);target<end;target++) {
            CandleAnalyzer.Candle c=candles.get(target);
            if(c.direction!=1 && c.direction!=-1) continue;
            List<CandleAnalyzer.Candle> prior=candles.subList(Math.max(0,target-8),target);
            double[] f=CandleAnalyzer.featuresFromCandles(prior,top,bottom);
            if(f!=null) out.add(new Example(f,c.direction==1?1:0));
        }
        return out;
    }
    private VisualHistory() {}
}
