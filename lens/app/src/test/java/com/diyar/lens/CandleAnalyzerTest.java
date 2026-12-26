package com.diyar.lens;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class CandleAnalyzerTest {
    @Test public void bullishSequenceProducesFiniteEightFeaturesAndPositiveMove() {
        List<CandleAnalyzer.Candle> candles=new ArrayList<>();
        for(int i=0;i<8;i++) {
            int y=75-i*6;
            candles.add(new CandleAnalyzer.Candle(1,i*5,y,y+8,12));
        }
        double[] features=CandleAnalyzer.featuresFromCandles(candles,0,100);
        assertNotNull(features);
        assertEquals(8,features.length);
        assertTrue(features[2]>0);
        for(double f:features) assertTrue(Double.isFinite(f));
    }
    @Test public void bearishSequenceProducesNegativeMove() {
        List<CandleAnalyzer.Candle> candles=new ArrayList<>();
        for(int i=0;i<8;i++) {
            int y=20+i*6;
            candles.add(new CandleAnalyzer.Candle(-1,i*5,y,y+8,12));
        }
        double[] features=CandleAnalyzer.featuresFromCandles(candles,0,100);
        assertNotNull(features);
        assertTrue(features[2]<0);
    }
    @Test public void insufficientCandlesAreRejected() {
        List<CandleAnalyzer.Candle> candles=new ArrayList<>();
        for(int i=0;i<3;i++) candles.add(new CandleAnalyzer.Candle(1,i,10,20,4));
        assertNull(CandleAnalyzer.featuresFromCandles(candles,0,100));
    }
    @Test public void adaptiveWidthAcceptsWidePhoneCandlesAndRejectsWideUiBars() {
        assertTrue(CandleAnalyzer.isValidCandleCluster(84,180,300,691));
        assertTrue(CandleAnalyzer.isValidCandleCluster(45,90,120,691));
        assertFalse(CandleAnalyzer.isValidCandleCluster(300,120,900,691));
        assertFalse(CandleAnalyzer.isValidCandleCluster(64,19,210,691)); // horizontal trade marker, not a candle
    }

    @Test public void tinyTextFragmentsAreNotCandleClusters() {
        assertFalse(CandleAnalyzer.isValidCandleCluster(8,3,2,691));
        assertTrue(CandleAnalyzer.maximumCandleWidth(691)>27);
    }

    @Test public void featuresUseOnlyLatestEightCandles() {
        List<CandleAnalyzer.Candle> eight=new ArrayList<>();
        List<CandleAnalyzer.Candle> ten=new ArrayList<>();
        for(int i=0;i<10;i++) {
            CandleAnalyzer.Candle c=new CandleAnalyzer.Candle(1,i*5,70-i*4,78-i*4,10);
            ten.add(c);
            if(i>=2) eight.add(c);
        }
        double[] a=CandleAnalyzer.featuresFromCandles(eight,0,100);
        double[] b=CandleAnalyzer.featuresFromCandles(ten,0,100);
        assertArrayEquals(a,b,0.0000001);
    }
}
