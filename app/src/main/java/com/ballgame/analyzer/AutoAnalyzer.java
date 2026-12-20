package com.ballgame.analyzer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Offline, machine-specific vision measurements. No trained model or hardcoded event times.
 * Input: 360x640 portrait RGB, original presentation timestamps in seconds.
 * The result describes recorded motion, not a guaranteed future outcome. */
public final class AutoAnalyzer {
    public static final int W=360,H=640;
    private static final int N=W*H, GW=40,GH=24;
    public static final class Box {
        public final int l,t,r,b;
        Box(int l,int t,int r,int b){this.l=l;this.t=t;this.r=r;this.b=b;}
    }
    public static final class Ball {
        public final double time,x,y; public final int area;
        final Ball previous; final int count; final double startY;
        Ball(double t,double x,double y,int a,Ball p){time=t;this.x=x;this.y=y;area=a;previous=p;count=p==null?1:p.count+1;startY=p==null?y:p.startY;}
    }
    public static final class Result {
        public double period=Double.NaN,rpm=Double.NaN,repeatError=Double.NaN,press=Double.NaN,firstBall=Double.NaN,lastBall=Double.NaN,nearWheel=Double.NaN;
        public int frames,wheelFrames,pathFrames; public double duration;
        public boolean redRimCandidate;
        public String summary(){
            StringBuilder s=new StringBuilder();
            s.append("Analyzed ").append(frames).append(" frames (").append(fmt(duration,2)).append(" s between first and last frame).\n");
            s.append("Wheel-like region detected: ").append(wheelFrames).append("/").append(frames).append(" frames.\n");
            if(Double.isFinite(period))s.append("Estimated wheel speed: ").append(fmt(rpm,2)).append(" RPM\nOne rotation: ").append(fmt(period,2)).append(" seconds\n");
            else s.append("Wheel speed: not enough clear repeating motion.\n");
            if(Double.isFinite(press))s.append("Possible button press: ").append(fmt(press,3)).append(" s\n");
            else s.append("Button press: not reliably detected.\n");
            if(Double.isFinite(firstBall))s.append("Orange ball seen descending: ").append(fmt(firstBall,3)).append("–").append(fmt(lastBall,3)).append(" s (").append(pathFrames).append(" tracked frames)\n");
            else s.append("Ball descent: not reliably detected.\n");
            if(Double.isFinite(nearWheel)){
                s.append("Ball last seen near wheel: ").append(fmt(nearWheel,3)).append(" s\n");
                if(Double.isFinite(press))s.append("Press to last visible ball: about ").append(fmt((nearWheel-press)*1000,0)).append(" ms\n");
                s.append(redRimCandidate?"Red prize marking near the ball: possible jackpot; confirm visually.\n":"Prize outcome: not identified.\n");
            }
            return s.append("\nThese are video observations. Electrical switch time, exact landing, and future outcomes are not established.").toString();
        }
    }
    private static String fmt(double d,int n){return String.format(java.util.Locale.US,"%."+n+"f",d);}
    private static int red(int c){return (c>>>16)&255;}private static int green(int c){return (c>>>8)&255;}private static int blue(int c){return c&255;}
    private static boolean white(int c){int r=red(c),g=green(c),b=blue(c);return r>155&&g>145&&b>125&&Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<65;}
    public static Box wheel(int[] rgb){
        int[] rows=new int[H],cols=new int[W];double[] smooth=new double[H];
        for(int y=288;y<557;y++)for(int x=30;x<330;x++)if(white(rgb[y*W+x]))rows[y]++;
        int peak=0;for(int y=4;y<H-4;y++){for(int k=-4;k<=4;k++)smooth[y]+=rows[y+k]/9.0;if(smooth[y]>smooth[peak])peak=y;}
        if(smooth[peak]<80)return null;
        int t=peak,b=peak;double threshold=smooth[peak]*.40;
        while(t>0&&smooth[t]>threshold)t--;while(b<H-1&&smooth[b]>threshold)b++;
        if(b-t<75||b-t>235)return null;
        int count=0;for(int y=t;y<b;y++)for(int x=30;x<330;x++)if(white(rgb[y*W+x])){cols[x]++;count++;}
        int l=30,r=329,n=0;for(int x=30;x<330;x++){n+=cols[x];if(n>=count*.025){l=x;break;}}
        n=0;for(int x=329;x>=30;x--){n+=cols[x];if(n>=count*.025){r=x;break;}}
        if(r-l<155)return null;return new Box(l,t,r,b);
    }
    private static float[] signature(int[] rgb,Box q){
        float[] f=new float[GW*GH*3];double[] sum=new double[3],sq=new double[3];int n=0;
        for(int y=0;y<GH;y++)for(int x=0;x<GW;x++){
            double r=0,g=0,b=0;
            for(int j=0;j<3;j++)for(int i=0;i<3;i++){
                int px=q.l+(int)((x+(i+.5)/3)*(q.r-q.l)/GW),py=q.t+(int)((y+(j+.5)/3)*(q.b-q.t)/GH);
                int c=rgb[py*W+px];r+=red(c);g+=green(c);b+=blue(c);
            }
            double[] v={(r-g)/9,(b-g)/9,(r+g+b)/27};
            for(int k=0;k<3;k++){f[n++]=(float)v[k];sum[k]+=v[k];sq[k]+=v[k]*v[k];}
        }
        for(int i=0;i<f.length;i++){int k=i%3;double mean=sum[k]/(GW*GH),sd=Math.sqrt(Math.max(1,sq[k]/(GW*GH)-mean*mean));f[i]=(float)((f[i]-mean)/sd);}
        return f;
    }
    private static final class Sample {final double t;final float[] f;Sample(double t,float[] f){this.t=t;this.f=f;}}
    private static final class Button {final double t;final int n;Button(double t,int n){this.t=t;this.n=n;}}
    private final ArrayList<Sample> samples=new ArrayList<>();
    private final ArrayList<Button> buttons=new ArrayList<>();
    private final ArrayList<Ball> recent=new ArrayList<>();
    private final boolean[] mask=new boolean[N];
    private final int[] queue=new int[N];
    private int[] prev,prev2;private Ball best;private double bestScore;
    private boolean bestRim;private int frames,wheelFrames;private double start=Double.NaN,last=Double.NaN,lastSample=-100;
    public Box latestWheel;public Ball latestBall;
    public void add(int[] rgb,double t){
        if(rgb.length!=N||!Double.isFinite(t)||Double.isFinite(last)&&t<=last)return;
        if(!Double.isFinite(start))start=t;last=t;frames++;
        Box q=wheel(rgb);latestWheel=q;latestBall=null;
        if(q!=null){
            wheelFrames++;
            if(t-lastSample>=.062&&samples.size()<480){samples.add(new Sample(t,signature(rgb,q)));lastSample=t;}
        }
        int count=0;
        for(int y=531;y<H;y++)for(int x=108;x<252;x++){
            int c=rgb[y*W+x],r=red(c),g=green(c),b=blue(c);
            if(b>100&&b-r>50&&g-r>20&&b>g*.95)count++;
        }
        buttons.add(new Button(t,count));
        if(q!=null&&prev2!=null){
            Arrays.fill(mask,false);
            for(int y=51;y<Math.min(H-1,q.t+3);y++)for(int x=140;x<209;x++){
                int k=y*W+x,c=rgb[k],p=prev2[k],r=red(c),g=green(c),b=blue(c);
                int diff=Math.max(Math.abs(r-red(p)),Math.max(Math.abs(g-green(p)),Math.abs(b-blue(p))));
                mask[k]=r>165&&r-g>20&&g-b>15&&r-b>55&&diff>25;
            }
            ArrayList<Ball> next=new ArrayList<>();
            for(int y=51;y<Math.min(H-1,q.t+3);y++)for(int x=140;x<209;x++){
                int k=y*W+x;if(!mask[k])continue;
                int h=0,n=1,minX=x,maxX=x,minY=y,maxY=y;long sx=0,sy=0;queue[0]=k;mask[k]=false;
                while(h<n){
                    int p=queue[h++],xx=p%W,yy=p/W;sx+=xx;sy+=yy;
                    minX=Math.min(minX,xx);maxX=Math.max(maxX,xx);minY=Math.min(minY,yy);maxY=Math.max(maxY,yy);
                    for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                        int nx=xx+dx,ny=yy+dy;if(nx<140||nx>=209||ny<51||ny>=Math.min(H-1,q.t+3))continue;
                        int v=ny*W+nx;if(mask[v]){mask[v]=false;queue[n++]=v;}
                    }
                }
                int ww=maxX-minX+1,hh=maxY-minY+1;
                if(n<45||n>1000||ww<7||hh<5||hh>ww*3.5||ww>hh*3.5)continue;
                double cx=(double)sx/n,cy=(double)sy/n;
                Ball parent=null;double ps=-1;
                for(Ball old:recent){
                    double dt=t-old.time,dy=cy-old.y;
                    if(dt<=0||dt>.12||Math.abs(cx-old.x)>22||dy< -4||dy>Math.max(18,1200*dt))continue;
                    double score=old.count*10+(old.y-old.startY)*.08-Math.abs(cx-old.x)*.1;
                    if(score>ps){ps=score;parent=old;}
                }
                if(parent==null&&cy>H*.31)continue;
                Ball ball=new Ball(t,cx,cy,n,parent);next.add(ball);
                if(latestBall==null||ball.count>latestBall.count)latestBall=ball;
                double descent=cy-ball.startY;
                if(ball.count>=5&&descent>90&&cy>q.t-60){
                    double score=descent+ball.count*4;
                    if(score>bestScore){bestScore=score;best=ball;bestRim=redMark(rgb,q,cx);}
                }
            }
            recent.removeIf(p->t-p.time>.12);recent.addAll(next);
        }
        prev2=prev;prev=rgb.clone();
    }
    private static boolean redMark(int[] rgb,Box q,double x){
        int n=0,total=0;
        for(int y=q.t;y<Math.min(q.t+30,q.b);y++)for(int xx=Math.max(q.l,(int)x-28);xx<Math.min(q.r,(int)x+28);xx++){
            int c=rgb[y*W+xx];total++;if(red(c)>125&&red(c)-green(c)>32&&red(c)-blue(c)>25)n++;
        }
        return total>0&&n>total*.13;
    }
    public Result finish(){
        Result r=new Result();r.frames=frames;r.wheelFrames=wheelFrames;r.duration=frames>0?last-start:0;
        if(best!=null){
            Ball p=best;while(p.previous!=null)p=p.previous;
            r.firstBall=p.time;r.lastBall=best.time;r.nearWheel=best.time;r.pathFrames=best.count;r.redRimCandidate=bestRim;
            double strongest=0;
            for(int i=1;i<buttons.size();i++){
                Button a=buttons.get(i-1),b=buttons.get(i);double dt=r.firstBall-b.t;
                if(dt<.08||dt>1.8||a.n<200||b.t-a.t>.12)continue;
                double drop=a.n-b.n;if(drop>strongest&&drop>100&&drop/a.n>.25){strongest=drop;r.press=b.t;}
            }
        }
        if(samples.size()>=45&&wheelFrames>=frames*.65){
            ArrayList<double[]> scores=new ArrayList<>();
            for(int lag=1;lag<=samples.size()-12;lag++){
                double dt=samples.get(lag).t-samples.get(0).t;if(dt<3||dt>12)continue;
                double cost=0,period=0;int n=0;
                for(int i=lag;i<samples.size();i++){
                    Sample a=samples.get(i-lag),b=samples.get(i);double d=b.t-a.t;
                    if(Math.abs(d-dt)>.18)continue;
                    double sum=0;for(int j=0;j<a.f.length;j++){double e=a.f[j]-b.f[j];sum+=e*e;}
                    cost+=sum/a.f.length;period+=d;n++;
                }
                if(n>=12)scores.add(new double[]{cost/n,period/n,n});
            }
            double[] winner=null;for(double[] a:scores)if(winner==null||a[0]<winner[0])winner=a;
            if(winner!=null){
                double alt=Double.POSITIVE_INFINITY;for(double[] a:scores)if(Math.abs(a[1]-winner[1])>.5)alt=Math.min(alt,a[0]);
                if(winner[0]<.85&&Double.isFinite(alt)&&alt-winner[0]>.10){r.period=winner[1];r.rpm=60/r.period;r.repeatError=winner[0];}
            }
        }
        return r;
    }
}
