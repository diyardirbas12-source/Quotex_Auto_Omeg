package com.diyar.lens;

import android.content.Context;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/** Daily background refresh; free OTCFeed limits are respected by running once per UTC day. */
public final class OtcFeedSyncWorker extends Worker {
    public OtcFeedSyncWorker(Context context,WorkerParameters params) { super(context,params); }

    @Override public Result doWork() {
        Context context=getApplicationContext();
        String key;
        try { key=OtcApiKeyStore.load(context); }
        catch(Exception e) {
            context.getSharedPreferences("otc_feed",0).edit()
                .putString("last_error","Unable to decrypt API key: "+e.getClass().getSimpleName()).apply();
            return Result.success();
        }
        if(key==null || key.trim().isEmpty()) return Result.success();
        String today=java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
        if(today.equals(context.getSharedPreferences("otc_feed",0).getString("last_sync_day","")))
            return Result.success();
        try {
            OtcFeedSync.sync(context,key);
            return Result.success();
        } catch(Exception e) {
            String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
            context.getSharedPreferences("otc_feed",0).edit().putString("last_error",message).apply();
            String lower=message.toLowerCase(java.util.Locale.US);
            if(lower.contains("401") || lower.contains("403") || lower.contains("invalid_api_key") ||
                    lower.contains("daily_quota") || lower.contains("rate_limited") ||
                    lower.contains("daily limit") || lower.contains("history_not_in_plan"))
                return Result.success();
            return Result.retry();
        }
    }
}
