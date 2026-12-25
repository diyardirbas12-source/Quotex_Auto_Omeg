package com.diyar.lens;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lightweight frame-to-frame association by candle x-position. It measures
 * visual continuity only; it does not identify a market candle or recover OHLC.
 */
final class CandleTracker {
    static final class Snapshot {
        final int matched,current,stableFrames;
        final double stability;
        Snapshot(int matched,int current,int stableFrames,double stability) {
            this.matched=matched; this.current=current;
            this.stableFrames=stableFrames; this.stability=stability;
        }
    }

    private List<CandleAnalyzer.Candle> previous=new ArrayList<>();
    private int stableFrames=0;

    synchronized Snapshot update(List<CandleAnalyzer.Candle> current,int screenWidth) {
        if(current==null || current.size()<4) {
            reset();
            return new Snapshot(0,current==null?0:current.size(),0,0);
        }
        if(previous.isEmpty()) {
            previous=new ArrayList<>(current);
            stableFrames=1;
            return new Snapshot(0,current.size(),stableFrames,0);
        }

        int tolerance=Math.max(5,Math.max(1,screenWidth)/90);
        int paired=Math.min(previous.size(),current.size());
        List<Integer> shifts=new ArrayList<>();
        for(int i=0;i<paired;i++) shifts.add(current.get(i).x-previous.get(i).x);
        Collections.sort(shifts);
        int medianShift=shifts.get(shifts.size()/2);

        // A whole-chart pan or viewport jump must not be mistaken for stable
        // candles merely because the edge candles happen to overlap.
        if(Math.abs(medianShift)>tolerance) {
            previous=new ArrayList<>(current);
            stableFrames=1;
            return new Snapshot(0,current.size(),stableFrames,0);
        }

        boolean[] used=new boolean[previous.size()];
        int matched=0;
        for(CandleAnalyzer.Candle now:current) {
            int alignedX=now.x-medianShift;
            int best=-1,bestDistance=tolerance+1;
            for(int i=0;i<previous.size();i++) {
                if(used[i]) continue;
                CandleAnalyzer.Candle old=previous.get(i);
                int distance=Math.abs(alignedX-old.x);
                if(distance<=tolerance && distance<bestDistance) {
                    best=i;
                    bestDistance=distance;
                }
            }
            if(best>=0) {
                used[best]=true;
                matched++;
            }
        }

        double stability=matched/(double)Math.max(previous.size(),current.size());
        stableFrames=stability>=0.55?Math.min(100,stableFrames+1):1;
        previous=new ArrayList<>(current);
        return new Snapshot(matched,current.size(),stableFrames,stability);
    }

    synchronized void reset() {
        previous.clear();
        stableFrames=0;
    }
}
