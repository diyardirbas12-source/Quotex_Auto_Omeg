package com.diyar.lens;

/**
 * Describes the direction of the currently visible chart, not the next candle.
 * Uses only CandleAnalyzer's screen-derived feature vector and freshness gates.
 */
final class LiveChartBias {
    static final class Result {
        final String direction;
        final int strengthIndex;
        final double score;
        Result(String direction,int strengthIndex,double score) {
            this.direction=direction;
            this.strengthIndex=strengthIndex;
            this.score=score;
        }
    }

    private LiveChartBias() {}

    static Result analyze(double[] f,int candleCount,int stableFrames,
                          double stability,double quality) {
        if(f==null || f.length!=8 || candleCount<6 || stableFrames<3 ||
                !Double.isFinite(stability) || stability<0.75 ||
                !Double.isFinite(quality) || quality<0.65 || quality>1.0) {
            return new Result("WAIT",0,0.0);
        }
        for(double v:f) if(!Double.isFinite(v)) return new Result("WAIT",0,0.0);

        // Recent and medium momentum dominate; the remaining terms temper
        // the estimate with price displacement, reversal, range and run data.
        double score =
            0.28*f[0] +
            0.20*f[1] +
            0.14*f[2] +
            0.10*f[3] +
            0.08*f[5] +
            0.08*f[6] +
            0.12*f[7];

        if(Math.abs(score)<1e-9) {
            score=0.60*f[7]+0.40*f[0];
        }
        String direction=score>=0.0?"UP":"DOWN";
        int index=(int)Math.round(Math.min(1.0,Math.abs(score))*100.0);
        return new Result(direction,index,score);
    }
}
