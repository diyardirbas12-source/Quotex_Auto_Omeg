package com.diyar.lens;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class CandleTrackerTest {
    private List<CandleAnalyzer.Candle> candles(int shift,int direction) {
        List<CandleAnalyzer.Candle> out=new ArrayList<>();
        for(int i=0;i<8;i++) {
            int x=40+i*18+shift;
            out.add(new CandleAnalyzer.Candle(direction,x,30+i,45+i,10));
        }
        return out;
    }

    @Test public void stableFramesAreAssociatedAcrossSmallPixelChanges() {
        CandleTracker tracker=new CandleTracker();
        tracker.update(candles(0,1),720);
        CandleTracker.Snapshot second=tracker.update(candles(3,-1),720);
        assertEquals(8,second.matched);
        assertEquals(1.0,second.stability,0.0001);
        assertEquals(2,second.stableFrames);
    }

    @Test public void largeLayoutShiftRestartsStabilityCount() {
        CandleTracker tracker=new CandleTracker();
        tracker.update(candles(0,1),720);
        CandleTracker.Snapshot shifted=tracker.update(candles(100,1),720);
        assertEquals(0,shifted.matched);
        assertEquals(1,shifted.stableFrames);
    }

    @Test public void insufficientFrameResetsTracker() {
        CandleTracker tracker=new CandleTracker();
        tracker.update(candles(0,1),720);
        List<CandleAnalyzer.Candle> few=candles(0,1).subList(0,3);
        CandleTracker.Snapshot result=tracker.update(few,720);
        assertEquals(0,result.stableFrames);
    }
}
