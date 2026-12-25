package com.diyar.lens;

import android.media.Image;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight, on-device chart pixel parser. It detects colored candle-like
 * clusters; it does not claim OCR-grade or broker-feed accuracy.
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
        final String detail;

        Result(List<Candle> candles, double[] features, String detail) {
            this.candles = candles;
            this.features = features;
            this.detail = detail;
        }
    }

    private static final class Column {
        int x, direction, minY, maxY, count;
        Column(int x, int direction, int minY, int maxY, int count) {
            this.x=x; this.direction=direction; this.minY=minY; this.maxY=maxY; this.count=count;
        }
    }

    private static final class Cluster {
        int direction, firstX, lastX, minY, maxY, count, weightedX;
        Cluster(Column c) {
            direction=c.direction; firstX=c.x; lastX=c.x;
            minY=c.minY; maxY=c.maxY; count=c.count; weightedX=c.x*c.count;
        }
        void add(Column c) {
            lastX=c.x; minY=Math.min(minY,c.minY); maxY=Math.max(maxY,c.maxY);
            count+=c.count; weightedX+=c.x*c.count;
        }
        Candle finish() {
            return new Candle(direction, count==0 ? (firstX+lastX)/2 : weightedX/count, minY, maxY, count);
        }
    }

    private CandleAnalyzer() {}

    static Result analyze(Image image, int left, int top, int right, int bottom) {
        if (image == null) return new Result(new ArrayList<Candle>(), null, "No frame");
        int width=image.getWidth(), height=image.getHeight();
        left=Math.max(0,Math.min(width-1,left));
        right=Math.max(left+1,Math.min(width,right));
        top=Math.max(0,Math.min(height-1,top));
        bottom=Math.max(top+1,Math.min(height,bottom));
        Image.Plane[] planes=image.getPlanes();
        if (planes.length==0) return new Result(new ArrayList<Candle>(), null, "No image plane");
        ByteBuffer buffer=planes[0].getBuffer();
        int rowStride=planes[0].getRowStride();
        int pixelStride=planes[0].getPixelStride();
        List<Column> columns=new ArrayList<>();
        for (int x=left; x<right; x++) {
            int red=0, green=0, redMin=bottom, redMax=top, greenMin=bottom, greenMax=top;
            for (int y=top; y<bottom; y+=2) {
                int index=y*rowStride+x*pixelStride;
                if (index<0 || index+2>=buffer.limit()) continue;
                int r=buffer.get(index)&255;
                int g=buffer.get(index+1)&255;
                int b=buffer.get(index+2)&255;
                if (g>82 && g>r*1.24 && g>b*1.12) {
                    green++; greenMin=Math.min(greenMin,y); greenMax=Math.max(greenMax,y);
                } else if (r>82 && r>g*1.24 && r>b*1.12) {
                    red++; redMin=Math.min(redMin,y); redMax=Math.max(redMax,y);
                }
            }
            int count=Math.max(red,green);
            if (count>=2) {
                if (green>red) columns.add(new Column(x,1,greenMin,greenMax,green));
                else if (red>green) columns.add(new Column(x,-1,redMin,redMax,red));
            }
        }

        List<Candle> candles=new ArrayList<>();
        Cluster current=null;
        for (Column c:columns) {
            if (current==null || current.direction!=c.direction || c.x-current.lastX>3) {
                if (current!=null) addCluster(candles,current);
                current=new Cluster(c);
            } else current.add(c);
        }
        if (current!=null) addCluster(candles,current);

        if (candles.size()<4) {
            return new Result(candles,null,"Found "+candles.size()+" candle-like groups; need at least 4");
        }
        double[] features=features(candles,top,bottom);
        return new Result(candles,features,"Detected "+candles.size()+" candle-like groups");
    }

    private static void addCluster(List<Candle> list, Cluster cluster) {
        int width=cluster.lastX-cluster.firstX+1;
        if (width<=24 && cluster.count>=3 && cluster.maxY>=cluster.minY) list.add(cluster.finish());
    }

    private static double[] features(List<Candle> candles, int top, int bottom) {
        int n=candles.size(), start=Math.max(0,n-8), count=n-start;
        double[] direction=new double[count], close=new double[count], range=new double[count];
        double up=0, averageRange=0;
        for (int i=0;i<count;i++) {
            Candle c=candles.get(start+i);
            direction[i]=c.direction;
            int closeY=c.direction>0 ? c.highY : c.lowY;
            close[i]=1.0-((double)(closeY-top)/(double)Math.max(1,bottom-top));
            range[i]=(double)(c.lowY-c.highY)/(double)Math.max(1,bottom-top);
            if (c.direction>0) up++;
            averageRange+=range[i];
        }
        averageRange/=count;
        double mom3=mean(direction,Math.max(0,count-3),count);
        double mom6=mean(direction,Math.max(0,count-6),count);
        double priceMove=count>=4 ? close[count-1]-close[count-4] : 0;
        double previous=mean(direction,Math.max(0,count-4),Math.max(0,count-1));
        double reversal=(direction[count-1]-previous)/2.0;
        double expansion=averageRange>0.0001 ? range[count-1]/averageRange-1.0 : 0;
        double upRatio=up/count;
        int run=1;
        for (int i=count-2;i>=0 && direction[i]==direction[count-1];i--) run++;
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

    private static double mean(double[] a,int from,int to) {
        if (to<=from) return 0;
        double sum=0; for(int i=from;i<to;i++) sum+=a[i];
        return sum/(to-from);
    }
    private static double clamp(double x,double min,double max) {
        return Math.max(min,Math.min(max,x));
    }
}
