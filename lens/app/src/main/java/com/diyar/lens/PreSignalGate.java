package com.diyar.lens;

/** Refuses a directional alert when the live Quotex screen frame is stale or ambiguous. */
final class PreSignalGate {
    static final class Decision {
        final String label;
        Decision(String label) { this.label=label; }
    }

    private PreSignalGate() {}

    static String frameFailure(boolean hasFeatures,long frameAgeMs,int stableFrames,
                               double stability,double quality,int candleCount) {
        if(!hasFeatures || candleCount<4) return "NO_CANDLES";
        if(candleCount<6) return "TOO_FEW_CANDLES";
        if(frameAgeMs<0 || frameAgeMs>2000) return "STALE_FRAME";
        if(stableFrames<3 || stability<0.75) return "UNSTABLE_TRACK";
        if(quality<0.65 || quality>1.0 || Double.isNaN(quality)) return "LOW_QUALITY";
        return null;
    }

    static Decision decide(boolean modelReady,String modelLabel) {
        if(!modelReady) return new Decision("WAIT");
        if("UP".equals(modelLabel)) return new Decision("UP");
        if("DOWN".equals(modelLabel)) return new Decision("DOWN");
        return new Decision("WAIT");
    }
}
