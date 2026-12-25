package com.diyar.lens;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Separate OHLC research pipeline. It never feeds the screen-pixel model:
 * OHLC inputs and visual-pixel inputs have different semantics.
 */
final class OhlcResearch {
    static final String DATA_URL = "https://raw.githubusercontent.com/getdata-finance/eurusd-1m-ohlcv-forex-historical-data/main/EURUSD_1m.csv";
    static final String DATASET = "EURUSD 1-minute Forex (external reference; NOT Quotex/OTC)";
    private static final int MAX_ROWS = 500000;
    private static final int MIN_SAMPLES = 2000;
    private static final int FEATURES = 8;
    private static final int MAX_LOCAL_SYMBOL_CANDLES = 200000;

    static final class Report {
        final String summary, weights;
        final int bars, samples, skipped;
        final boolean ready,edgeQualified;
        final double accuracy, baseline, brier;
        Report(String summary,String weights,int bars,int samples,int skipped,boolean ready,boolean edgeQualified,double accuracy,double baseline,double brier) {
            this.summary=summary; this.weights=weights; this.bars=bars; this.samples=samples;
            this.skipped=skipped; this.ready=ready; this.edgeQualified=edgeQualified; this.accuracy=accuracy;
            this.baseline=baseline; this.brier=brier;
        }
    }

    static final class BatchReport {
        final String summary;
        final int symbolsAttempted,symbolsTrained,symbolsQualified,totalCandles,totalSamples,failed;
        BatchReport(String summary,int attempted,int trained,int qualified,int candles,int samples,int failed) {
            this.summary=summary; this.symbolsAttempted=attempted; this.symbolsTrained=trained; this.symbolsQualified=qualified;
            this.totalCandles=candles; this.totalSamples=samples; this.failed=failed;
        }
    }

    static String normalizeQuotexSymbol(String raw) {
        if(raw==null) throw new IllegalArgumentException("Quotex OTC symbol is required.");
        String symbol=raw.trim();
        if(!symbol.matches("(?i)[A-Z0-9]{3,16}_otc"))
            throw new IllegalArgumentException("Use a Quotex OTC symbol such as EURUSD_otc; other brokers are not allowed.");
        return symbol.substring(0,symbol.length()-4).toUpperCase(Locale.US)+"_otc";
    }

    static Report downloadQuotexOtcAndTrain(Context context,String apiKey,String symbol) throws Exception {
        if(apiKey==null || apiKey.trim().isEmpty()) throw new IllegalArgumentException("Enter your independent OTC data API key in the app.");
        return downloadOtcSource(context,apiKey,symbol,false);
    }


    static BatchReport discoverAndTrainTopQuotexSymbols(Context context,String apiKey,String preferredSymbol) throws Exception {
        if(apiKey==null || apiKey.trim().isEmpty())
            throw new IllegalArgumentException("Enter your independent OTC data API key.");
        String safePreferred=normalizeQuotexSymbol(preferredSymbol);
        HttpURLConnection connection=(HttpURLConnection)new URL("https://otcfeed.com/v1/symbols").openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(30000);
        connection.setRequestProperty("User-Agent","QuotexLens/0.6.0");
        connection.setRequestProperty("Authorization","Bearer "+apiKey.trim());
        JSONObject root;
        try {
            int code=connection.getResponseCode();
            InputStream response=code>=200 && code<300?connection.getInputStream():connection.getErrorStream();
            if(response==null) throw new IOException("OTC symbol list HTTP "+code);
            String body;
            try(InputStream in=response; ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                byte[] buffer=new byte[8192]; int n,total=0;
                while((n=in.read(buffer))!=-1) {
                    total+=n; if(total>5*1024*1024) throw new IOException("Symbol list too large");
                    out.write(buffer,0,n);
                }
                body=out.toString("UTF-8");
            }
            root=new JSONObject(body);
            if(code<200 || code>=300 || !root.optBoolean("ok",false))
                throw new IOException("OTC symbol list error: "+root.optString("error","HTTP "+code));
        } finally { connection.disconnect(); }

        JSONArray all=root.optJSONArray("symbols");
        if(all==null) throw new IOException("Provider returned no symbol list");
        TreeMap<Integer,List<String>> ranked=new TreeMap<>(Collections.reverseOrder());
        boolean preferredFound=false;
        for(int i=0;i<all.length();i++) {
            JSONObject item=all.optJSONObject(i);
            if(item==null) continue;
            String symbol=item.optString("symbol","");
            if(!"quotex".equalsIgnoreCase(item.optString("broker",""))) continue;
            if(!symbol.toLowerCase(Locale.US).endsWith("_otc")) continue;
            try { symbol=normalizeQuotexSymbol(symbol); } catch(Exception ignored) { continue; }
            if(symbol.equalsIgnoreCase(safePreferred)) preferredFound=true;
            int bars=item.optInt("bars_1m",0);
            List<String> list=ranked.get(bars);
            if(list==null) { list=new ArrayList<>(); ranked.put(bars,list); }
            list.add(symbol);
        }
        LinkedHashSet<String> selected=new LinkedHashSet<>();
        if(preferredFound) selected.add(safePreferred);
        for(List<String> list:ranked.values()) {
            Collections.sort(list);
            for(String symbol:list) {
                if(selected.size()>=5) break;
                selected.add(symbol);
            }
            if(selected.size()>=5) break;
        }
        if(selected.isEmpty()) throw new IOException("No Quotex OTC symbols were found in the provider manifest");
        BatchReport batch=downloadQuotexOtcBatchAndTrain(context,apiKey,selected.toArray(new String[0]));
        return new BatchReport("Provider discovered "+all.length()+" total symbols; selected up to five Quotex OTC pairs, preferring "+safePreferred+" when listed.\n"+
            batch.summary,batch.symbolsAttempted,batch.symbolsTrained,batch.symbolsQualified,batch.totalCandles,batch.totalSamples,batch.failed);
    }

    static BatchReport downloadQuotexOtcBatchAndTrain(Context context,String apiKey,String[] symbols) {
        if(apiKey==null || apiKey.trim().isEmpty())
            throw new IllegalArgumentException("Enter your independent OTC data API key in the app.");
        if(symbols==null || symbols.length==0) throw new IllegalArgumentException("No Quotex symbols selected.");
        LinkedHashSet<String> unique=new LinkedHashSet<>();
        for(String raw:symbols) {
            if(raw==null) continue;
            if(raw.trim().isEmpty()) continue;
            String symbol=normalizeQuotexSymbol(raw);
            unique.add(symbol);
        }
        if(unique.isEmpty()) throw new IllegalArgumentException("No valid Quotex OTC symbols.");
        if(unique.size()>5) throw new IllegalArgumentException("Free plan batch is capped at five symbols per day.");
        int candles=0,samples=0,trained=0,qualified=0,failed=0,attempted=0;
        StringBuilder report=new StringBuilder("Quotex OTC multi-symbol collection (each pair trained separately)\n");
        report.append("No pooling across assets; symbols keep individual weights and reports.\n\n");
        for(String symbol:unique) {
            attempted++;
            try {
                Report r=downloadOtcSource(context,apiKey,symbol,false);
                candles+=r.bars; samples+=r.samples;
                if(r.ready) trained++;
                if(r.edgeQualified) qualified++;
                report.append("• ").append(symbol).append("\n").append(r.summary).append("\n\n");
            } catch(Exception e) {
                failed++;
                String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                report.append("• ").append(symbol).append(" — FAILED: ").append(message).append("\n\n");
                if(message.contains("daily_quota_exceeded") || message.contains("Daily limit") ||
                        message.contains("Daily quota")) break;
            }
        }
        report.append("TOTAL: ").append(attempted).append(" attempted of ").append(unique.size()).append(" selected • ")
            .append(trained).append(" models met the research training minimum • ")
            .append(qualified).append(" passed strict out-of-sample edge checks • ")
            .append(candles).append(" valid candles • ").append(samples)
            .append(" next-candle labels • ").append(failed).append(" failed.\n")
            .append("Pairs are not pooled. A model marked trained has not necessarily shown an out-of-sample edge.");
        return new BatchReport(report.toString(),attempted,trained,qualified,candles,samples,failed);
    }

    static Report downloadQuotexSandboxAndTrain(Context context,String symbol) throws Exception {
        return downloadOtcSource(context,null,symbol,true);
    }

    private static Report downloadOtcSource(Context context,String apiKey,String symbol,boolean sandbox) throws Exception {
        symbol=normalizeQuotexSymbol(symbol);
        String prefix=sandbox?"https://otcfeed.com/v1/sandbox/candles?":"https://otcfeed.com/v1/candles?";
        String url=prefix+"symbol="+java.net.URLEncoder.encode(symbol,"UTF-8")+
            "&broker=quotex&tf=1m&limit=5000";
        if(!sandbox) {
            long to=System.currentTimeMillis()/1000L;
            long from=to-3L*86400L;
            url+="&from="+from+"&to="+to;
        }
        HttpURLConnection connection=(HttpURLConnection)new URL(url).openConnection();
        connection.setConnectTimeout(20000); connection.setReadTimeout(60000);
        connection.setRequestProperty("User-Agent","QuotexLens/0.6.0");
        if(!sandbox) connection.setRequestProperty("Authorization","Bearer "+apiKey.trim());
        try {
            int code=connection.getResponseCode();
            InputStream response=code>=200 && code<300?connection.getInputStream():connection.getErrorStream();
            if(response==null) throw new IOException("OTC data API HTTP "+code);
            String body;
            try(InputStream in=response; ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                byte[] buffer=new byte[8192]; int n,total=0;
                while((n=in.read(buffer))!=-1) {
                    total+=n;
                    if(total>10*1024*1024) throw new IOException("OTC response exceeds 10 MB limit");
                    out.write(buffer,0,n);
                }
                body=out.toString("UTF-8");
            }
            JSONObject root=new JSONObject(body);
            if(code<200 || code>=300 || !root.optBoolean("ok",false)) {
                throw new IOException("OTC provider error: "+root.optString("error","HTTP "+code)+
                    " "+root.optString("code",""));
            }
            String returnedSymbol=root.optString("symbol",symbol);
            if(!symbol.equalsIgnoreCase(returnedSymbol)) throw new IOException("Provider symbol mismatch: "+returnedSymbol);
            String returnedBroker=root.optString("broker","");
            if(!sandbox && !"quotex".equalsIgnoreCase(returnedBroker))
                throw new IOException("Rejected non-Quotex or unverified source: "+returnedBroker);
            JSONArray candles=root.optJSONArray("candles");
            if(candles==null || candles.length()==0) throw new IOException("Provider returned no candles for "+symbol);
            TreeMap<Long,JSONObject> ordered=new TreeMap<>();
            int incomplete=0;
            for(int i=0;i<candles.length();i++) {
                JSONObject candle=candles.getJSONObject(i);
                if(candle.has("complete") && !candle.optBoolean("complete",false)) { incomplete++; continue; }
                ordered.put(candle.getLong("time"),candle);
            }
            StringBuilder csv=new StringBuilder("datetime,open,high,low,close\n");
            for(Map.Entry<Long,JSONObject> entry:ordered.entrySet()) {
                JSONObject candle=entry.getValue();
                csv.append(Instant.ofEpochSecond(entry.getKey())).append(',')
                    .append(candle.getDouble("open")).append(',')
                    .append(candle.getDouble("high")).append(',')
                    .append(candle.getDouble("low")).append(',')
                    .append(candle.getDouble("close")).append('\n');
            }
            if(ordered.size()<100) throw new IOException("Only "+ordered.size()+" complete OTC candles returned");
            String source=sandbox
                ? "OTCFeed fixed public Quotex "+symbol+" 1-minute sandbox archive (11-13 Dec 2026; NOT live data)"
                : "Quotex "+symbol+" 1-minute OTC candles via independent OTCFeed API (free key: 15-minute delay; history limits apply)";
            if(root.optBoolean("history_limited",false)) source+=" [history limited]";
            ArchiveStats archive=writeSymbolCsv(context,symbol,csv.toString(),sandbox);
            String trainedSource=source+(sandbox?"":" | locally accumulated per-symbol archive");
            Report trained;
            try(Reader reader=new BufferedReader(new InputStreamReader(new FileInputStream(archive.file),StandardCharsets.UTF_8))) {
                trained=analyze(reader,trainedSource);
            }
            String enriched=trained.summary+"\nAPI response complete bars: "+ordered.size()+
                " • new timestamps added locally: "+archive.added+
                " • accumulated unique bars retained: "+archive.total+
                "\nIncomplete/forming bars excluded from this response: "+incomplete+
                (sandbox?"\nSandbox replay only; not live or current market data.":"\nIndependent provider; not affiliated with Quotex. Free-key responses are delayed; archive grows locally across collection days.");
            Report report=new Report(enriched,trained.weights,trained.bars,trained.samples,trained.skipped+incomplete,
                trained.ready,trained.edgeQualified,trained.accuracy,trained.baseline,trained.brier);
            save(context,report,source);
            saveSymbol(context,report,source,symbol,sandbox);
            return report;
        } finally { connection.disconnect(); }
    }

    private static final class Bars {
        long[] time=new long[4096];
        double[] open=new double[4096],high=new double[4096],low=new double[4096],close=new double[4096];
        String first="",last="";
        int n,skipped;
        void add(long t,double o,double h,double l,double c,String stamp) {
            if(n>=MAX_ROWS) return;
            if(n>0 && t<=time[n-1]) { skipped++; return; }
            if(!(o>0 && h>0 && l>0 && c>0) || h<Math.max(o,c) || l>Math.min(o,c) || h<l) {
                skipped++; return;
            }
            if(n==time.length) {
                int z=Math.min(MAX_ROWS,time.length*2);
                time=Arrays.copyOf(time,z); open=Arrays.copyOf(open,z); high=Arrays.copyOf(high,z);
                low=Arrays.copyOf(low,z); close=Arrays.copyOf(close,z);
            }
            time[n]=t; open[n]=o; high[n]=h; low[n]=l; close[n]=c;
            if(n==0) first=stamp;
            last=stamp; n++;
        }
    }

    private static final class Model {
        final double[] w,mean,scale;
        Model(double[] w,double[] mean,double[] scale) { this.w=w; this.mean=mean; this.scale=scale; }
        double probability(double[] x) {
            double z=w[0];
            for(int j=0;j<FEATURES;j++) z+=w[j+1]*((x[j]-mean[j])/scale[j]);
            z=Math.max(-25,Math.min(25,z));
            return 1.0/(1.0+Math.exp(-z));
        }
    }

    private OhlcResearch() {}


    static BatchReport importQuotexPairScanZip(Context context,InputStream archive) throws Exception {
        if(archive==null) throw new IOException("No ZIP input");
        Map<String,String> csvFiles=new HashMap<>();
        JSONObject manifest=null;
        int totalBytes=0,entries=0;
        try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(new BufferedInputStream(archive),StandardCharsets.UTF_8)) {
            java.util.zip.ZipEntry entry;
            while((entry=zip.getNextEntry())!=null) {
                if(entry.isDirectory()) { zip.closeEntry(); continue; }
                entries++;
                if(entries>100) throw new IOException("ZIP contains too many entries");
                String name=entry.getName().replace('\\','/');
                if(name.startsWith("/") || name.contains("../")) throw new IOException("Unsafe ZIP path");
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                byte[] buffer=new byte[8192]; int n;
                while((n=zip.read(buffer))!=-1) {
                    totalBytes+=n;
                    if(totalBytes>50*1024*1024) throw new IOException("Uncompressed ZIP exceeds 50 MB limit");
                    out.write(buffer,0,n);
                }
                byte[] bytes=out.toByteArray();
                if(name.endsWith("pair_scan_report.json")) {
                    manifest=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
                } else if(name.startsWith("quotex-pair-scan/") && name.endsWith("_1m.csv")) {
                    String base=name.substring(name.lastIndexOf('/')+1);
                    String symbol=base.substring(0,base.length()-"_1m.csv".length());
                    symbol=normalizeQuotexSymbol(symbol);
                    csvFiles.put(symbol,new String(bytes,StandardCharsets.UTF_8));
                } else if(name.endsWith("_1m.csv")) {
                    String base=name.substring(name.lastIndexOf('/')+1);
                    String symbol=base.substring(0,base.length()-"_1m.csv".length());
                    symbol=normalizeQuotexSymbol(symbol);
                    csvFiles.put(symbol,new String(bytes,StandardCharsets.UTF_8));
                }
                zip.closeEntry();
            }
        }
        if(manifest==null) throw new IOException("Missing pair_scan_report.json source manifest");
        if(!"OTCFeed independent source".equals(manifest.optString("provider","")) ||
                !"quotex".equalsIgnoreCase(manifest.optString("broker_filter","")) ||
                !"endswith _otc".equalsIgnoreCase(manifest.optString("symbol_filter","")))
            throw new IOException("ZIP manifest does not prove an OTCFeed Quotex-only dataset");
        JSONObject symbols=manifest.optJSONObject("symbols");
        if(symbols==null) throw new IOException("Manifest has no per-symbol metadata");
        int attempted=0,trained=0,qualified=0,candles=0,samples=0,failed=0;
        StringBuilder summary=new StringBuilder("Imported OTCFeed Quotex scan ZIP. Every symbol remains separate.\n");
        summary.append("No-key public previews are delayed and very short; accumulation creates more history only when new timestamps arrive.\n\n");
        java.util.Iterator<String> iterator=symbols.keys();
        while(iterator.hasNext()) {
            String symbol=normalizeQuotexSymbol(iterator.next());
            JSONObject meta=symbols.optJSONObject(symbol);
            if(meta==null) {
                java.util.Iterator<String> manifestKeys=symbols.keys();
                while(manifestKeys.hasNext()) {
                    String candidate=manifestKeys.next();
                    try {
                        if(normalizeQuotexSymbol(candidate).equals(symbol)) {
                            meta=symbols.optJSONObject(candidate);
                            break;
                        }
                    } catch(Exception ignored) {}
                }
            }
            if(meta==null || !"quotex".equalsIgnoreCase(meta.optString("broker",""))) continue;
            String csv=csvFiles.get(symbol);
            if(csv==null) {
                failed++;
                summary.append(symbol).append(" — CSV missing from ZIP\n");
                continue;
            }
            attempted++;
            try {
                ArchiveStats archiveStats=writeSymbolCsv(context,symbol,csv,false);
                String source="OTCFeed independent Quotex "+symbol+" 1m preview imported from multi-symbol scan ZIP";
                Report research;
                try(Reader reader=new BufferedReader(new InputStreamReader(new FileInputStream(archiveStats.file),StandardCharsets.UTF_8))) {
                    research=analyze(reader,source);
                }
                String detail=research.summary+"\nNew unique timestamps added by this import: "+archiveStats.added+
                    " | accumulated unique candles: "+archiveStats.total+
                    "\nSource is independent and not affiliated with Quotex. Public previews are delayed and not live.";
                Report saved=new Report(detail,research.weights,research.bars,research.samples,research.skipped,
                    research.ready,research.edgeQualified,research.accuracy,research.baseline,research.brier);
                saveSymbol(context,saved,source,symbol,false);
                candles+=saved.bars;
                samples+=saved.samples;
                if(saved.ready) trained++;
                if(saved.edgeQualified) qualified++;
                summary.append("===== ").append(symbol).append(" =====\n").append(detail).append("\n\n");
            } catch(Exception e) {
                failed++;
                summary.append(symbol).append(" — FAILED: ")
                    .append(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()).append("\n");
            }
        }
        summary.append("TOTAL: ").append(attempted).append(" attempted • ").append(trained)
            .append(" met minimum training samples • ").append(qualified)
            .append(" passed strict out-of-sample qualification • ").append(candles)
            .append(" accumulated bars counted across symbols • ").append(samples).append(" next-candle labels • ")
            .append(failed).append(" failures. Do not treat multi-symbol sums as one price series.");
        return new BatchReport(summary.toString(),attempted,trained,qualified,candles,samples,failed);
    }

    static Report downloadAndTrain(Context context) throws Exception {
        File target=new File(context.getFilesDir(),"eurusd_1m_reference.csv");
        HttpURLConnection connection=(HttpURLConnection)new URL(DATA_URL).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setRequestProperty("User-Agent","QuotexLens/0.6.0");
        connection.setRequestProperty("Accept-Encoding","identity");
        try {
            int code=connection.getResponseCode();
            if(code!=200) throw new IOException("Dataset download HTTP "+code);
            long length=connection.getContentLengthLong();
            if(length>50L*1024L*1024L) throw new IOException("Dataset exceeds 50 MB safety limit");
            File temp=new File(target.getParentFile(),target.getName()+".part");
            try(InputStream in=connection.getInputStream(); OutputStream out=new BufferedOutputStream(new FileOutputStream(temp))) {
                byte[] buffer=new byte[32768]; int read; long total=0;
                while((read=in.read(buffer))!=-1) {
                    total+=read;
                    if(total>50L*1024L*1024L) throw new IOException("Dataset exceeds 50 MB safety limit");
                    out.write(buffer,0,read);
                }
            }
            if(!temp.renameTo(target)) {
                if(target.exists()) target.delete();
                if(!temp.renameTo(target)) throw new IOException("Cannot save downloaded dataset");
            }
        } finally { connection.disconnect(); }
        try(InputStream in=new BufferedInputStream(new FileInputStream(target))) {
            Report report=analyze(new InputStreamReader(in,StandardCharsets.UTF_8),DATASET);
            save(context,report,DATASET);
            return report;
        }
    }

    static Report importAndTrain(Context context,InputStream input,String source) throws Exception {
        try(Reader reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))) {
            Report report=analyze(reader,source);
            save(context,report,source);
            return report;
        }
    }

    static Report analyze(Reader input) throws IOException { return analyze(input,"Imported OHLC CSV"); }

    static Report analyze(Reader input,String datasetDescription) throws IOException {
        Bars bars=new Bars();
        try(BufferedReader reader=new BufferedReader(input,65536)) {
            String header=reader.readLine();
            if(header==null) throw new IOException("CSV is empty");
            String[] names=header.toLowerCase(Locale.US).replace("﻿","").split(",",-1);
            int ti=find(names,"datetime_utc","timestamp_utc","datetime","timestamp","time","date");
            int oi=find(names,"open","o"), hi=find(names,"high","h"), li=find(names,"low","l"), ci=find(names,"close","c");
            if(ti<0||oi<0||hi<0||li<0||ci<0)
                throw new IOException("Required CSV columns: datetime, open, high, low, close");
            String line; int lineNo=1;
            while((line=reader.readLine())!=null) {
                lineNo++;
                if(line.trim().isEmpty()) continue;
                String[] p=line.split(",",-1);
                int max=Math.max(ti,Math.max(oi,Math.max(hi,Math.max(li,ci))));
                if(p.length<=max) { bars.skipped++; continue; }
                try {
                    String stamp=clean(p[ti]);
                    long t=parseTime(stamp);
                    double o=num(p[oi]),h=num(p[hi]),l=num(p[li]),c=num(p[ci]);
                    bars.add(t,o,h,l,c,stamp);
                } catch(Exception ignored) { bars.skipped++; }
                if(bars.n>=MAX_ROWS) break;
            }
        }
        if(bars.n<100) throw new IOException("Only "+bars.n+" valid OHLC rows were found; at least 100 are required");
        return trainBars(bars,datasetDescription);
    }

    private static int find(String[] a,String... options) {
        for(String option:options) {
            for(int i=0;i<a.length;i++) {
                String s=clean(a[i]).toLowerCase(Locale.US);
                if(s.equals(option)) return i;
            }
        }
        return -1;
    }
    private static String clean(String s) { return s.trim().replace("\"",""); }
    private static double num(String s) {
        double v=Double.parseDouble(clean(s));
        if(Double.isNaN(v)||Double.isInfinite(v)) throw new NumberFormatException("non-finite");
        return v;
    }
    private static long parseTime(String s) {
        try { return Instant.parse(s).toEpochMilli(); } catch(DateTimeParseException ignored) {}
        try { return OffsetDateTime.parse(s).toInstant().toEpochMilli(); } catch(DateTimeParseException ignored) {}
        try { return LocalDateTime.parse(s.replace(" ","T")).toInstant(ZoneOffset.UTC).toEpochMilli(); }
        catch(DateTimeParseException ignored) {}
        try {
            long value=Long.parseLong(s);
            // CSV epoch values may be seconds (10 digits) or milliseconds (13 digits).
            return value>=0 && value<100000000000L ? value*1000L : value;
        } catch(NumberFormatException ignored) {}
        throw new IllegalArgumentException("Invalid timestamp: "+s);
    }

    private static Report trainBars(Bars b,String datasetDescription) {
        int capacity=b.n-8;
        if(capacity<100) throw new IllegalArgumentException("Not enough sequential candles");
        double[][] x=new double[capacity][FEATURES];
        byte[] y=new byte[capacity];
        int used=0,up=0,down=0;
        for(int i=7;i<b.n-1;i++) {
            // Require a continuous 1-minute input window plus the target bar.
            boolean continuous=true;
            for(int j=i-6;j<=i+1;j++) {
                if(b.time[j]-b.time[j-1]!=60000L) { continuous=false; break; }
            }
            if(!continuous) continue;
            double target=b.close[i+1]-b.open[i+1];
            if(target==0) continue;
            x[used]=features(b,i);
            y[used]=(byte)(target>0?1:0);
            if(y[used]==1) up++; else down++;
            used++;
        }
        if(used<MIN_SAMPLES || up<100 || down<100) {
            String text="Dataset: "+datasetDescription+"\nOHLC rows: "+b.n+" | usable labels: "+used+" (UP "+up+", DOWN "+down+")\n"+
                "Insufficient for a reliable research split. Need at least "+MIN_SAMPLES+" non-doji next-candle labels.";
            return new Report(text,"",b.n,used,b.skipped,false,false,0,0,0);
        }
        x=Arrays.copyOf(x,used); y=Arrays.copyOf(y,used);
        int trainBoundary=(int)(used*0.70), valBoundary=(int)(used*0.85);
        // Embargo eight consecutive labels at each boundary because adjacent feature
        // vectors share up to seven of their eight candle inputs.
        int trainEnd=Math.max(0,trainBoundary-8);
        int validationStart=Math.min(valBoundary,trainBoundary+8);
        int testStart=Math.min(used,valBoundary+8);
        Model validation=fit(x,y,0,trainEnd);
        Metrics validationMetrics=evaluate(validation,x,y,validationStart,valBoundary);
        // Final test model may use the entire pre-test history, but no test label.
        Model testModel=fit(x,y,0,Math.max(trainEnd,valBoundary-8));
        Metrics test=evaluate(testModel,x,y,testStart,used);
        // After scoring the untouched final partition, refit research weights on all
        // historical labels so no usable historical row is left out of the final artifact.
        // The reported final test remains the pre-refit benchmark.
        Model production=fit(x,y,0,used);
        int testUp=0,testDown=0;
        for(int i=testStart;i<used;i++) if(y[i]==1) testUp++; else testDown++;
        String packed=pack(production);
        double nextUp=production.probability(features(b,b.n-1));
        boolean edgeQualified=test.n>=500 && test.accuracy>test.baseline &&
            test.brier<0.25 && test.wilsonLower>test.baseline;
        double nextConfidence=Math.max(nextUp,1.0-nextUp);
        String nextDirection=!edgeQualified || nextConfidence<0.55 ? "WAIT — no validated edge" :
            (nextUp>=0.5?"UP":"DOWN");
        String text=String.format(Locale.US,
            "Dataset: "+datasetDescription+"\n"+
            "Valid candles: %d | skipped/invalid rows: %d\n"+
            "Period: %s to %s\n"+
            "Labels: %d (UP %d / DOWN %d)\n"+
            "Chronological split: 70%% train / 15%% validation / 15%% final test\n"+
            "Validation accuracy: %.2f%% | Brier: %.4f\n"+
            "FINAL untouched test: %.2f%% accuracy | majority baseline %.2f%% | Brier %.4f | n=%d (UP %d / DOWN %d)\n"+
            "Production weights refit on all %d historical labels after test scoring.\n"+
            "Strict edge qualification: %s | Wilson 95%% lower bound %.2f%% vs majority baseline %.2f%%.\n"+
            "This research model is not connected to live screen predictions.",
            b.n,b.skipped,b.first,b.last,used,up,down,
            validationMetrics.accuracy*100,validationMetrics.brier,
            test.accuracy*100,test.baseline*100,test.brier,test.n,testUp,testDown,used,edgeQualified?"PASS":"FAIL",test.wilsonLower*100,test.baseline*100);
        String nextDirectionArabic="UP".equals(nextDirection)?"صعود":
            ("DOWN".equals(nextDirection)?"هبوط":"انتظار — لا توجد أفضلية مثبتة");
        text += "\nLatest closed candle: "+b.last+
            " | next 1m research estimate: "+nextDirection+
            " | raw model P(UP): "+String.format(Locale.US,"%.1f%%",nextUp*100.0)+
            "\nاتجاه الشمعة التالية (بحثي): "+nextDirectionArabic+
            "\n(بيانات OTCFeed المجانية متأخرة 15 دقيقة؛ ليست إشارة لحظية أو ضمانًا للربح — not a trading signal)";
        return new Report(text,packed,b.n,used,b.skipped,true,edgeQualified,test.accuracy,test.baseline,test.brier);
    }

    private static double[] features(Bars b,int i) {
        double[] d=new double[8];
        double sumRange=0,up=0;
        double[] ranges=new double[8];
        int[] direction=new int[8];
        for(int k=0;k<8;k++) {
            int j=i-7+k;
            direction[k]=b.close[j]>b.open[j]?1:(b.close[j]<b.open[j]?-1:0);
            ranges[k]=(b.high[j]-b.low[j])/b.close[j];
            sumRange+=ranges[k];
            if(direction[k]>0) up++;
        }
        double avg=sumRange/8.0;
        double m3=(direction[5]+direction[6]+direction[7])/3.0;
        double m6=0;
        for(int k=2;k<8;k++) m6+=direction[k]/6.0;
        double ret3=Math.log(b.close[i]/b.close[i-3]);
        double scaledRet=ret3/(Math.max(1e-9,avg)*Math.sqrt(3.0));
        double span=Math.max(1e-12,b.high[i]-b.low[i]);
        double body=(b.close[i]-b.open[i])/span;
        double expansion=avg>1e-12?ranges[7]/avg-1.0:0;
        int run=1;
        for(int k=6;k>=0 && direction[k]==direction[7];k--) run++;
        d[0]=clamp(m3,-1,1);
        d[1]=clamp(m6,-1,1);
        d[2]=clamp(scaledRet/3.0,-1,1);
        d[3]=clamp(body,-1,1);
        d[4]=clamp(avg*1000.0,0,2);
        d[5]=clamp(expansion/3.0,-1,1);
        d[6]=clamp((up/8.0-0.5)*2.0,-1,1);
        d[7]=clamp((direction[7]==0?0:direction[7]*run/8.0),-1,1);
        return d;
    }

    private static final class Metrics {
        int n,correct,up,down; double accuracy,baseline,brier,wilsonLower;
    }

    private static Metrics evaluate(Model m,double[][] x,byte[] y,int from,int to) {
        Metrics a=new Metrics(); a.n=to-from;
        for(int i=from;i<to;i++) {
            double p=m.probability(x[i]); int predicted=p>=0.5?1:0;
            if(predicted==y[i]) a.correct++;
            if(y[i]==1) a.up++; else a.down++;
            double e=p-y[i]; a.brier+=e*e;
        }
        a.accuracy=(double)a.correct/Math.max(1,a.n);
        a.baseline=(double)Math.max(a.up,a.down)/Math.max(1,a.n);
        a.brier/=Math.max(1,a.n);
        if(a.n>0) {
            double z=1.96,z2=z*z,p=a.accuracy;
            double denominator=1.0+z2/a.n;
            double center=p+z2/(2.0*a.n);
            double radius=z*Math.sqrt((p*(1.0-p)/a.n)+(z2/(4.0*a.n*a.n)));
            a.wilsonLower=(center-radius)/denominator;
        }
        return a;
    }

    private static Model fit(double[][] x,byte[] y,int from,int to) {
        int count=to-from;
        double[] mean=new double[FEATURES],scale=new double[FEATURES];
        for(int i=from;i<to;i++) for(int j=0;j<FEATURES;j++) mean[j]+=x[i][j]/count;
        for(int i=from;i<to;i++) for(int j=0;j<FEATURES;j++) {
            double e=x[i][j]-mean[j]; scale[j]+=e*e/count;
        }
        for(int j=0;j<FEATURES;j++) { scale[j]=Math.sqrt(scale[j]); if(scale[j]<1e-8) scale[j]=1; }
        int positives=0;
        for(int i=from;i<to;i++) if(y[i]==1) positives++;
        int negatives=count-positives;
        double wp=count/(2.0*Math.max(1,positives)), wn=count/(2.0*Math.max(1,negatives));
        double[] w=new double[FEATURES+1];
        for(int epoch=0;epoch<140;epoch++) {
            double[] g=new double[FEATURES+1];
            for(int i=from;i<to;i++) {
                double z=w[0];
                for(int j=0;j<FEATURES;j++) z+=w[j+1]*((x[i][j]-mean[j])/scale[j]);
                z=Math.max(-20,Math.min(20,z));
                double p=1.0/(1.0+Math.exp(-z));
                double error=(p-y[i])*(y[i]==1?wp:wn);
                g[0]+=error;
                for(int j=0;j<FEATURES;j++) g[j+1]+=error*((x[i][j]-mean[j])/scale[j]);
            }
            double largest=0,rate=0.035;
            for(int j=0;j<w.length;j++) {
                double grad=g[j]/count+(j==0?0:0.02*w[j]);
                w[j]-=rate*grad;
                largest=Math.max(largest,Math.abs(grad));
            }
            if(largest<0.00002) break;
        }
        return new Model(w,mean,scale);
    }

    private static String pack(Model m) {
        StringBuilder s=new StringBuilder();
        for(double v:m.w) { if(s.length()>0)s.append(','); s.append(String.format(Locale.US,"%.10f",v)); }
        s.append('|');
        for(double v:m.mean) { if(s.charAt(s.length()-1)!='|')s.append(','); s.append(String.format(Locale.US,"%.10f",v)); }
        s.append('|');
        for(double v:m.scale) { if(s.charAt(s.length()-1)!='|')s.append(','); s.append(String.format(Locale.US,"%.10f",v)); }
        return s.toString();
    }

    private static void save(Context c,Report r,String source) {
        saveToPreferences(c,r,source,"ohlc_research");
    }

    private static void saveSymbol(Context c,Report r,String source,String symbol,boolean sandbox) {
        String safe=symbol.toLowerCase(Locale.US).replaceAll("[^a-z0-9_]","_");
        saveToPreferences(c,r,source,"ohlc_research_"+safe+(sandbox?"_sandbox":""));
    }

    private static void saveToPreferences(Context c,Report r,String source,String name) {
        android.content.SharedPreferences.Editor e=c.getSharedPreferences(name,0).edit()
            .putString("source",source).putString("summary",r.summary).putInt("bars",r.bars)
            .putInt("samples",r.samples).putBoolean("ready",r.ready).putBoolean("edge_qualified",r.edgeQualified);
        if(r.ready) e.putString("weights",r.weights).putFloat("test_accuracy",(float)r.accuracy)
            .putFloat("test_baseline",(float)r.baseline).putFloat("test_brier",(float)r.brier);
        else e.putBoolean("ready",false).remove("weights");
        e.apply();
    }

    private static final class ArchiveStats {
        final File file; final int total,added;
        ArchiveStats(File file,int total,int added) { this.file=file; this.total=total; this.added=added; }
    }

    private static ArchiveStats writeSymbolCsv(Context c,String symbol,String csv,boolean sandbox) throws IOException {
        String safe=symbol.toLowerCase(Locale.US).replaceAll("[^a-z0-9_]","_");
        File folder=new File(c.getFilesDir(),"quotex_otc_training");
        if(!folder.exists() && !folder.mkdirs()) throw new IOException("Cannot create OTC training folder");
        File dst=new File(folder,safe+(sandbox?"_sandbox":"")+"_1m.csv");
        TreeMap<Long,String> merged=new TreeMap<>();
        if(!sandbox && dst.isFile()) {
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(new FileInputStream(dst),StandardCharsets.UTF_8))) {
                String line=reader.readLine();
                while((line=reader.readLine())!=null) {
                    if(line.trim().isEmpty()) continue;
                    String[] cells=line.split(",",-1);
                    if(cells.length<5) continue;
                    try { merged.put(parseTime(clean(cells[0])),line); } catch(Exception ignored) {}
                }
            }
        }
        int added=0;
        try(BufferedReader reader=new BufferedReader(new StringReader(csv))) {
            reader.readLine();
            String line;
            while((line=reader.readLine())!=null) {
                if(line.trim().isEmpty()) continue;
                String[] cells=line.split(",",-1);
                if(cells.length<5) continue;
                try {
                    long timestamp=parseTime(clean(cells[0]));
                    if(!merged.containsKey(timestamp)) added++;
                    merged.put(timestamp,line); // newer provider value replaces the same minute
                } catch(Exception ignored) {}
            }
        }
        while(merged.size()>MAX_LOCAL_SYMBOL_CANDLES) merged.pollFirstEntry();
        File tmp=new File(folder,dst.getName()+".part");
        try(Writer writer=new OutputStreamWriter(new BufferedOutputStream(new FileOutputStream(tmp)),StandardCharsets.UTF_8)) {
            writer.write("datetime,open,high,low,close\n");
            for(String row:merged.values()) { writer.write(row); writer.write('\n'); }
            writer.flush();
        }
        try {
            java.nio.file.Files.move(tmp.toPath(),dst.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch(Exception moveError) {
            if(dst.exists() && !dst.delete()) throw new IOException("Cannot replace old CSV for "+symbol,moveError);
            if(!tmp.renameTo(dst)) throw new IOException("Cannot save CSV for "+symbol,moveError);
        }
        return new ArchiveStats(dst,merged.size(),added);
    }

    private static double clamp(double x,double min,double max) { return Math.max(min,Math.min(max,x)); }
}
