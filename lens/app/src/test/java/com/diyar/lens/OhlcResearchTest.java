package com.diyar.lens;

import org.junit.Test;
import java.io.StringReader;
import java.time.Instant;
import static org.junit.Assert.*;

public class OhlcResearchTest {
    private String synthetic(int bars) {
        StringBuilder csv=new StringBuilder("datetime,open,high,low,close,volume\n");
        double last=1.10000;
        Instant start=Instant.parse("2026-01-01T00:00:00Z");
        for(int i=0;i<bars;i++) {
            double open=last;
            int pattern=(i*17+i/7)%20;
            double change=(pattern<9?0.00012:-0.00011);
            double close=open+change;
            double high=Math.max(open,close)+0.00008;
            double low=Math.min(open,close)-0.00008;
            csv.append(start.plusSeconds(i*60L)).append(',')
                .append(open).append(',').append(high).append(',')
                .append(low).append(',').append(close).append(",100\n");
            last=close;
        }
        return csv.toString();
    }


    @Test public void normalizesQuotexOtcSuffixWithoutChangingSymbolIdentity() {
        assertEquals("EURUSD_otc",OhlcResearch.normalizeQuotexSymbol("eurusd_OTC"));
        assertEquals("XAUUSD_otc",OhlcResearch.normalizeQuotexSymbol("XAUUSD_otc"));
    }

    @Test public void rejectsOtherBrokerPrefixesAndMalformedSymbols() {
        for(String symbol:new String[]{"po.EURUSD_otc","fx.EURUSD","iq.EURUSD_otc","EURUSD","EUR USD_otc",""}) {
            try {
                OhlcResearch.normalizeQuotexSymbol(symbol);
                fail("Should reject symbol: "+symbol);
            } catch(IllegalArgumentException expected) {
                assertNotNull(expected.getMessage());
            }
        }
    }

    @Test public void trainsAndUsesChronologicalTest() throws Exception {
        OhlcResearch.Report report=OhlcResearch.analyze(new StringReader(synthetic(2300)));
        assertTrue(report.ready);
        assertEquals(2300,report.bars);
        assertTrue(report.samples>2000);
        assertTrue(Double.isFinite(report.accuracy));
        assertTrue(report.summary.contains("FINAL untouched test"));
        assertTrue(report.summary.contains("Imported OHLC CSV"));
        assertTrue(report.summary.contains("next 1m research estimate"));
        assertTrue(report.summary.contains("not a trading signal"));
    }

    @Test public void acceptsUnixSecondsTimestampsAndDetectsNoArtificialGaps() throws Exception {
        StringBuilder csv=new StringBuilder("time,open,high,low,close\n");
        double last=1.10000;
        long start=Instant.parse("2026-01-01T00:00:00Z").getEpochSecond();
        for(int i=0;i<2300;i++) {
            double open=last;
            double close=open+((i%3)==0?0.00012:-0.00008);
            double high=Math.max(open,close)+0.00005;
            double low=Math.min(open,close)-0.00005;
            csv.append(start+i*60L).append(',').append(open).append(',').append(high)
                .append(',').append(low).append(',').append(close).append('\n');
            last=close;
        }
        OhlcResearch.Report report=OhlcResearch.analyze(new StringReader(csv.toString()));
        assertEquals(2300,report.bars);
        assertTrue(report.samples>2000);
        assertTrue(report.ready);
    }

    @Test public void rejectsCsvWithoutRequiredOhlcColumns() throws Exception {
        try {
            OhlcResearch.analyze(new StringReader("date,price\n2026-01-01,1.2\n"));
            fail("Expected an invalid CSV error");
        } catch(java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("Required CSV columns"));
        }
    }

    @Test public void skipsInvalidAndOutOfOrderBars() throws Exception {
        String csv=synthetic(2200);
        String[] lines=csv.split("\n");
        StringBuilder changed=new StringBuilder(lines[0]).append('\n');
        for(int i=1;i<lines.length;i++) {
            if(i==100) {
                changed.append(lines[i-1]).append('\n');
                changed.append("bad,row\n");
            }
            changed.append(lines[i]).append('\n');
        }
        OhlcResearch.Report report=OhlcResearch.analyze(new StringReader(changed.toString()));
        assertEquals(2200,report.bars);
        assertTrue(report.skipped>=2);
    }
}
