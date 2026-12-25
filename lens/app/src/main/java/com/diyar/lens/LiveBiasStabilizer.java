package com.diyar.lens;

/**
 * Prevents one noisy screen frame from flipping the displayed chart bias.
 * This is display smoothing, not a learned predictor or a probability model.
 */
final class LiveBiasStabilizer {
    private static final int CONFIRM_FRAMES=3;
    private static final double ACTIVE_THRESHOLD=0.12;
    private static final double NEW_FRAME_WEIGHT=0.35;

    private double smoothedScore;
    private boolean initialized;
    private String direction="WAIT";
    private String pendingDirection="WAIT";
    private int pendingFrames;

    synchronized LiveChartBias.Result update(LiveChartBias.Result raw) {
        if(raw==null || "WAIT".equals(raw.direction) || !Double.isFinite(raw.score)) {
            reset();
            return new LiveChartBias.Result("WAIT",0,0.0);
        }

        if(!initialized) {
            smoothedScore=raw.score;
            initialized=true;
        } else {
            smoothedScore=(1.0-NEW_FRAME_WEIGHT)*smoothedScore+NEW_FRAME_WEIGHT*raw.score;
        }

        String candidate=Math.abs(smoothedScore)<ACTIVE_THRESHOLD
            ? "WAIT" : (smoothedScore>0.0?"UP":"DOWN");

        if(candidate.equals(direction)) {
            pendingDirection="WAIT";
            pendingFrames=0;
        } else {
            if(candidate.equals(pendingDirection)) pendingFrames++;
            else {
                pendingDirection=candidate;
                pendingFrames=1;
            }
            if(pendingFrames>=CONFIRM_FRAMES) {
                direction=candidate;
                pendingDirection="WAIT";
                pendingFrames=0;
            }
        }

        int strength="WAIT".equals(direction)?0:
            (int)Math.round(Math.min(1.0,Math.abs(smoothedScore))*100.0);
        return new LiveChartBias.Result(direction,strength,smoothedScore);
    }

    synchronized void reset() {
        smoothedScore=0.0;
        initialized=false;
        direction="WAIT";
        pendingDirection="WAIT";
        pendingFrames=0;
    }
}
