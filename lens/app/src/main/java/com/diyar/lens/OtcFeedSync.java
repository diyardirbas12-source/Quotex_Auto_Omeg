package com.diyar.lens;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** Downloads real Quotex-specific OTC candles from the independent OTCFeed provider.
 * Each pair is stored and trained separately; no forex or other-broker pooling. */
final class OtcFeedSync {
    private OtcFeedSync() {}

    static OhlcResearch.BatchReport sync(Context context,String apiKey) throws Exception {
        OhlcResearch.BatchReport report=OhlcResearch.discoverAndTrainTopQuotexSymbols(
            context,apiKey,"EURUSD_otc");
        SharedPreferences prefs=context.getSharedPreferences("otc_feed",Context.MODE_PRIVATE);
        SharedPreferences.Editor edit=prefs.edit()
            .putString("summary",report.summary)
            .putLong("last_sync_ms",System.currentTimeMillis())
            .putInt("symbols_attempted",report.symbolsAttempted)
            .putInt("symbols_trained",report.symbolsTrained)
            .putInt("symbols_qualified",report.symbolsQualified)
            .putInt("total_candles",report.totalCandles)
            .putInt("total_samples",report.totalSamples)
            .putInt("failed",report.failed)
            .remove("last_error");
        if(report.symbolsAttempted>report.failed)
            edit.putString("last_sync_day",LocalDate.now(ZoneOffset.UTC).toString());
        edit.apply();
        return report;
    }
}
