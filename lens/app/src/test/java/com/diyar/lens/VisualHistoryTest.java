package com.diyar.lens;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;

public class VisualHistoryTest {
    private List<CandleAnalyzer.Candle> candles(int n) {
        List<CandleAnalyzer.Candle> a=new ArrayList<>();
        for(int i=0;i<n;i++) a.add(new CandleAnalyzer.Candle(i%2==0?1:-1,i*10,20+i,30+i,10));
        return a;
    }
    @Test public void excludesNewestTwoAndUsesPriorOnly() {
        List<CandleAnalyzer.Candle> a=candles(10);
        List<VisualHistory.Example> e=VisualHistory.extract(a,0,100);
        assertEquals(4,e.size());
        assertEquals(1,e.get(0).label);
        assertArrayEquals(CandleAnalyzer.featuresFromCandles(a.subList(0,4),0,100),e.get(0).features,1e-9);
    }
    @Test public void insufficientOrInvalidBounds() {
        assertTrue(VisualHistory.extract(candles(6),0,100).isEmpty());
        assertTrue(VisualHistory.extract(candles(10),100,0).isEmpty());
    }
    @Test public void boundedBatch() {
        assertEquals(12,VisualHistory.extract(candles(50),0,100).size());
    }
}
