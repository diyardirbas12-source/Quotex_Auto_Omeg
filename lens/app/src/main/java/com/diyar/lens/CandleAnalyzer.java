package com.diyar.lens;

import android.media.Image;
import android.graphics.Rect;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight on-device pixel analysis for common red/green candle themes.
 * Results are visual estimates, not broker OHLC or tick data.
 */
final class CandleAnalyzer {
    static final class Candle {
        final int direction;
        final int x;
        final int highY;
        final int lowY;
        final int pixels;

        Candle(int direction, int x, int highY, int lowY, int pixels) {
            this.direction = direction;
            this.x = x;
            this.highY = highY;
            this.lowY = lowY;
            this.pixels = pixels;
        }
    }

    static final class Result {
        final List<Candle> candles;
        final double[] features;
        final double quality;
        final int supportPercent;
        final int resistancePercent;
        final String detail;

        Result(List<Candle> candles, double[] features, double quality,
               int supportPercent, int resistancePercent, String detail) {
            this.candles = candles;
            this.features = features;
            this.quality = quality;
            this.supportPercent = supportPercent;
            this.resistancePercent = resistancePercent;
            this.detail = detail;
        }
    }

    private static final class Column {
        final int x, direction, minY, maxY, count;
        final double contrast;
        Column(int x, int direction, int minY, int maxY, int count, double contrast) {
            this.x=x; this.direction=direction; this.minY=minY; this.maxY=maxY;
            this.count=count; this.contrast=contrast;
        }
    }

    private static final class Cluster {
        int direction, firstX, lastX, minY, maxY, count, weightedX;
        double contrast;
        Cluster(Column c) {
            direction=c.direction; firstX=c.x; lastX=c.x;
            minY=c.minY; maxY=c.maxY; count=c.count;
            weightedX=c.x*c.count; contrast=c.contrast*c.count;
        }
        void add(Column c) {
            lastX=c.x;
            minY=Math.min(minY,c.minY);
            maxY=Math.max(maxY,c.maxY);
            count+=c.count;
            weightedX+=c.x*c.count;
            contrast+=c.contrast*c.count;
        }
        Candle finish() {
            return new Candle(direction, count==0 ? (firstX+lastX)/2 : weightedX/count,
                minY, maxY, count);
        }
    }

    private CandleAnalyzer() {}

    static Result analyze(Image image, int left, int top, int right, int bottom) {
        return analyze(image,left,top,right,bottom,null);
    }

    /** Analyses the chart area while masking the Lens floating window. */
    static Result analyze(Image image,int left,int top,int right,int bottom,Rect exclusion) {
        List<Candle> empty = new ArrayList<>();
        if (image == null) return result(empty, null, 0, top, bottom, "No frame");
        int width=image.getWidth(), height=image.getHeight();
        left=Math.max(0,Math.min(width-1,left));
        right=Math.max(left+1,Math.min(width,right));
        top=Math.max(0,Math.min(height-1,top));
        bottom=Math.max(top+1,Math.min(height,bottom));

        Image.Plane[] planes=image.getPlanes();
        if (planes.length==0) return result(empty,null,0,top,bottom,"No image plane");
        ByteBuffer buffer=planes[0].getBuffer().duplicate();
        int base=buffer.position();
        int rowStride=planes[0].getRowStride();
        int pixelStride=planes[0].getPixelStride();
        int xStep=width>960?2:1;
        int yStep=Math.max(2,(bottom-top)/700);
        List<Column> columns=new ArrayList<>();
        double contrastTotal=0;
        int classifiedPixels=0;

        for (int x=left; x<right; x+=xStep) {
            int red=0, green=0, redMin=bottom, redMax=top, greenMin=bottom, greenMax=top;
            double redContrast=0, greenContrast=0;
            for (int y=top; y<bottom; y+=yStep) {
                if(exclusion!=null && !exclusion.isEmpty() && exclusion.contains(x,y)) continue;
                int index=base+y*rowStride+x*pixelStride;
                if (index<base || index+2>=buffer.limit()) continue;
                int r=buffer.get(index)&255;
                int g=buffer.get(index+1)&255;
                int b=buffer.get(index+2)&255;

                // Chroma-difference thresholds tolerate moderate anti-aliasing
                // while rejecting most grey grid lines and text.
                int greenScore=g-Math.max(r,b);
                int redScore=r-Math.max(g,b);
                if (g>=72 && greenScore>=22 && g>=r*1.12 && g>=b*1.08) {
                    green++;
                    greenMin=Math.min(greenMin,y);
                    greenMax=Math.max(greenMax,y);
                    greenContrast+=greenScore/255.0;
                } else if (r>=72 && redScore>=22 && r>=g*1.12 && r>=b*1.08) {
                    red++;
                    redMin=Math.min(redMin,y);
                    redMax=Math.max(redMax,y);
                    redContrast+=redScore/255.0;
                }
            }
            if (green>=2 || red>=2) {
                if (green>red) {
                    double c=greenContrast/green;
                    columns.add(new Column(x,1,greenMin,greenMax,green,c));
                    contrastTotal+=c*green;
                    classifiedPixels+=green;
                } else if (red>green) {
                    double c=redContrast/red;
                    columns.add(new Column(x,-1,redMin,redMax,red,c));
                    contrastTotal+=c*red;
                    classifiedPixels+=red;
                }
            }
        }

        List<Candle> candles=new ArrayList<>();
        Cluster current=null;
        for (Column c:columns) {
            int maxGap=xStep*2;
            if (current==null || current.direction!=c.direction || c.x-current.lastX>maxGap) {
                if (current!=null) addCluster(candles,current,right-left);
                current=new Cluster(c);
            } else {
                current.add(c);
            }
        }
        if (current!=null) addCluster(candles,current,right-left);

        if (candles.size()<4) {
            String detail="Detected "+candles.size()+" candle groups. At least 4 are required for chart context; 6 are required before a signal can be considered.";
            return result(candles,null,0,top,bottom,detail);
        }

        double[] features=featuresFromCandles(candles,top,bottom);
        double meanContrast=classifiedPixels==0?0:contrastTotal/classifiedPixels;
        double countQuality=Math.min(1.0,candles.size()/12.0);
        double quality=clamp(0.35+0.45*countQuality+0.20*Math.min(1.0,meanContrast*2.0),0,1);
        int support=findRepeatedLevel(candles,true,top,bottom);
        int resistance=findRepeatedLevel(candles,false,top,bottom);

        StringBuilder detail=new StringBuilder();
        detail.append("Detected ").append(candles.size()).append(" candle-like groups • visual quality ")
            .append(Math.round(quality*100)).append("%");
        if(support>=0) detail.append(" • support zone ~").append(support).append("%");
        if(resistance>=0) detail.append(" • resistance zone ~").append(resistance).append("%");
        return new Result(candles,features,quality,support,resistance,detail.toString());
    }

    private static Result result(List<Candle> candles,double[] features,double quality,
                                 int top,int bottom,String detail) {
        return new Result(candles,features,quality,-1,-1,detail);
    }

    /**
     * Mobile Quotex candles can occupy 6–15% of the chart width. The former
     * width/25 cap rejected real candle bodies on portrait screens.
     */
    static int maximumCandleWidth(int regionWidth) {
        return Math.max(28,Math.min(160,Math.max(1,regionWidth)/4));
    }

    static boolean isValidCandleCluster(int width,int height,int pixelCount,int regionWidth) {
        return width>=1 && width<=maximumCandleWidth(regionWidth) &&
            height>=Math.max(18,width/3) && pixelCount>=3;
    }

    private static void addCluster(List<Candle> list,Cluster cluster,int regionWidth) {
        int width=cluster.lastX-cluster.firstX+1;
        int height=cluster.maxY-cluster.minY+1;
        if(isValidCandleCluster(width,height,cluster.count,regionWidth)) {
            list.add(cluster.finish());
        }
    }

    static double[] featuresFromCandles(List<Candle> candles,int top,int bottom) {
        if(candles==null || candles.size()<4 || bottom<=top) return null;
        int n=candles.size(), start=Math.max(0,n-8), count=n-start;
        double[] direction=new double[count], close=new double[count], range=new double[count];
        double up=0, averageRange=0;
        double denominator=Math.max(1,bottom-top);
        for(int i=0;i<count;i++) {
            Candle c=candles.get(start+i);
            direction[i]=c.direction>0?1.0:-1.0;
            // Screen y grows downward: a bullish candle closes near its high.
            int closeY=c.direction>0?c.highY:c.lowY;
            close[i]=1.0-((double)(closeY-top)/denominator);
            range[i]=(double)Math.max(0,c.lowY-c.highY)/denominator;
            if(c.direction>0) up++;
            averageRange+=range[i];
        }
        averageRange/=count;
        double mom3=mean(direction,Math.max(0,count-3),count);
        double mom6=mean(direction,Math.max(0,count-6),count);
        double priceMove=count>=4?close[count-1]-close[count-4]:0;
        double previous=mean(direction,Math.max(0,count-4),Math.max(0,count-1));
        double reversal=(direction[count-1]-previous)/2.0;
        double expansion=averageRange>0.0001?range[count-1]/averageRange-1.0:0;
        double upRatio=up/count;
        int run=1;
        for(int i=count-2;i>=0 && direction[i]==direction[count-1];i--) run++;
        return new double[] {
            clamp(mom3,-1,1),
            clamp(mom6,-1,1),
            clamp(priceMove*5.0,-1,1),
            clamp(reversal,-1,1),
            clamp(averageRange*14.0,0,1),
            clamp(expansion/3.0,-1,1),
            clamp((upRatio-0.5)*2.0,-1,1),
            clamp(direction[count-1]*run/5.0,-1,1)
        };
    }

    private static int findRepeatedLevel(List<Candle> candles,boolean support,int top,int bottom) {
        int n=candles.size(), start=Math.max(0,n-24), tolerance=Math.max(3,(bottom-top)/90);
        int bestCount=0;
        double bestSum=0;
        for(int i=start;i<n;i++) {
            int candidate=support?candles.get(i).lowY:candles.get(i).highY;
            int hits=0; double sum=0;
            for(int j=start;j<n;j++) {
                int value=support?candles.get(j).lowY:candles.get(j).highY;
                if(Math.abs(value-candidate)<=tolerance) { hits++; sum+=value; }
            }
            if(hits>bestCount) { bestCount=hits; bestSum=sum; }
        }
        if(bestCount<2) return -1;
        double y=bestSum/bestCount;
        return (int)Math.round(clamp((y-top)/(double)Math.max(1,bottom-top)*100.0,0,100));
    }

    private static double mean(double[] a,int from,int to) {
        if(to<=from) return 0;
        double sum=0;
        for(int i=from;i<to;i++) sum+=a[i];
        return sum/(to-from);
    }
    private static double clamp(double value,double min,double max) {
        return Math.max(min,Math.min(max,value));
    }
}
