package com.diyar.lens;

/**
 * Requires a stable right-edge, closed-looking candle across consecutive
 * screen frames before assigning an automatic visual direction label.
 * It cannot verify broker OHLC or the broker's exact candle-close timestamp.
 */
final class AutoOutcomeVerifier {
    private int candidateDirection;
    private int candidateX;
    private int frames;
    private long firstAt;
    private long lastAt;

    int observe(int direction,int x,int stableFrames,double stability,double quality,
                long elapsedRealtime,int xTolerance) {
        if((direction!=1 && direction!=-1) || stableFrames<3 ||
                stability<0.60 || quality<0.65) {
            reset();
            return -1;
        }
        int tolerance=Math.max(5,xTolerance);
        boolean continuous=frames>0 && direction==candidateDirection &&
                Math.abs(x-candidateX)<=tolerance &&
                elapsedRealtime>=lastAt && elapsedRealtime-lastAt<=1200L;
        if(!continuous) {
            candidateDirection=direction;
            candidateX=x;
            frames=1;
            firstAt=elapsedRealtime;
            lastAt=elapsedRealtime;
            return -1;
        }
        frames++;
        candidateX=x;
        lastAt=elapsedRealtime;
        if(frames>=4 && elapsedRealtime-firstAt>=900L) {
            int label=candidateDirection>0?1:0;
            reset();
            return label;
        }
        return -1;
    }

    void reset() {
        candidateDirection=0;
        candidateX=0;
        frames=0;
        firstAt=0L;
        lastAt=0L;
    }
}
