package com.diyar.lens;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveChartBiasTest {
    @Test public void stableBullishScreenFeaturesProduceLiveUpBias() {
        double[] bullish={1.0,0.8,0.6,0.4,0.3,0.1,0.75,0.8};
        LiveChartBias.Result r=LiveChartBias.analyze(bullish,9,4,0.91,0.88);
        assertEquals("UP",r.direction);
        assertTrue(r.strengthIndex>0 && r.strengthIndex<=100);
    }

    @Test public void stableBearishScreenFeaturesProduceLiveDownBias() {
        double[] bearish={-1.0,-0.8,-0.6,-0.4,0.3,0.1,-0.75,-0.8};
        LiveChartBias.Result r=LiveChartBias.analyze(bearish,9,5,0.90,0.87);
        assertEquals("DOWN",r.direction);
        assertTrue(r.strengthIndex>0 && r.strengthIndex<=100);
    }

    @Test public void staleUnstableAndLowQualityFramesNeverReuseOldBias() {
        double[] bullish={1.0,0.8,0.6,0.4,0.3,0.1,0.75,0.8};
        assertEquals("WAIT",LiveChartBias.analyze(bullish,9,2,0.90,0.90).direction);
        assertEquals("WAIT",LiveChartBias.analyze(bullish,9,4,0.74,0.90).direction);
        assertEquals("WAIT",LiveChartBias.analyze(bullish,9,4,0.90,0.64).direction);
        assertEquals("WAIT",LiveChartBias.analyze(bullish,5,4,0.90,0.90).direction);
    }

    @Test public void invalidFeaturesAreRejected() {
        double[] invalid={1,1,1,1,1,1,1,Double.NaN};
        assertEquals("WAIT",LiveChartBias.analyze(invalid,9,4,0.9,0.9).direction);
    }
}
