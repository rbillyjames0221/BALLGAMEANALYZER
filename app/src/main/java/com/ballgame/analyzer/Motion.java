package com.ballgame.analyzer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Pure Java tracking/estimation primitives. Angles are radians, time is seconds. */
public final class Motion {
    public static final double TAU = 2 * Math.PI;
    public static double wrap(double a) { return ((a % TAU) + TAU) % TAU; }
    public static double signed(double a) { return wrap(a + Math.PI) - Math.PI; }
    public static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi,v)); }

    /** Projective mapping from the wheel plane to normalized image coordinates. */
    public static final class Wheel {
        private final double[] h;
        public Wheel(double cx,double cy,double ux,double uy,double vx,double vy) {
            if(Math.abs(ux*vy-uy*vx)<.003)throw new IllegalArgumentException("Wheel axes too small.");
            h=new double[]{ux,vx,cx,uy,vy,cy,0,0};
        }
        private Wheel(double[] h){this.h=h;}
        public static Wheel projective(float[] right,float[] near,float[] left,float[] far){
            float[][] p={right,near,left,far};double[][] uv={{1,0},{0,1},{-1,0},{0,-1}},a=new double[8][9];
            for(int i=0;i<4;i++){
                double u=uv[i][0],v=uv[i][1],x=p[i][0],y=p[i][1];
                a[2*i]=new double[]{u,v,1,0,0,0,-x*u,-x*v,x};
                a[2*i+1]=new double[]{0,0,0,u,v,1,-y*u,-y*v,y};
            }
            for(int j=0;j<8;j++){
                int best=j;for(int i=j+1;i<8;i++)if(Math.abs(a[i][j])>Math.abs(a[best][j]))best=i;
                if(Math.abs(a[best][j])<1e-8)throw new IllegalArgumentException("Degenerate wheel points.");
                double[] tmp=a[j];a[j]=a[best];a[best]=tmp;
                double d=a[j][j];for(int k=j;k<9;k++)a[j][k]/=d;
                for(int i=0;i<8;i++)if(i!=j){double q=a[i][j];for(int k=j;k<9;k++)a[i][k]-=q*a[j][k];}
            }
            double[] h=new double[8];for(int i=0;i<8;i++)h[i]=a[i][8];
            if(Math.hypot(h[6],h[7])>.80)throw new IllegalArgumentException("Extreme perspective; use a clearer view.");
            Wheel w=new Wheel(h);
            for(int i=0;i<4;i++)if(Math.abs(w.radius(p[i][0],p[i][1])-1)>.001)throw new IllegalArgumentException("Invalid ring geometry.");
            if(Math.abs(h[0]*h[4]-h[1]*h[3])<.002)throw new IllegalArgumentException("Wheel too small or nearly edge-on.");
            return w;
        }
        public double x(double a,double r){double u=r*Math.cos(a),v=r*Math.sin(a);return (h[0]*u+h[1]*v+h[2])/(1+h[6]*u+h[7]*v);}
        public double y(double a,double r){double u=r*Math.cos(a),v=r*Math.sin(a);return (h[3]*u+h[4]*v+h[5])/(1+h[6]*u+h[7]*v);}
        private double[] inverse(double x,double y){
            double a=h[0]-x*h[6],b=h[1]-x*h[7],c=h[3]-y*h[6],d=h[4]-y*h[7],e=x-h[2],f=y-h[5],det=a*d-b*c;
            if(Math.abs(det)<1e-10)return new double[]{Double.NaN,Double.NaN};
            return new double[]{(e*d-b*f)/det,(a*f-e*c)/det};
        }
        public double angle(double x,double y){double[] uv=inverse(x,y);return wrap(Math.atan2(uv[1],uv[0]));}
        public double radius(double x,double y){double[] uv=inverse(x,y);return Math.hypot(uv[0],uv[1]);}
    }

    public interface Pixels { int rgb(double x,double y); }
    /** Sample a small patch in wheel coordinates. Patch rotates with the wheel. */
    public static final class Tracker {
        private final Wheel wheel;
        private final int[] template;
        private final int bins=360;
        private final double markerRadius;
        public Tracker(Wheel wheel, Pixels first,double angle){this(wheel,first,angle,1);}
        public Tracker(Wheel wheel, Pixels first,double angle,double radius){
            if(!Double.isFinite(radius)||radius<.12||radius>1.35)throw new IllegalArgumentException("Marker outside calibrated wheel.");
            this.wheel=wheel;this.markerRadius=radius;
            template=patch(first,angle);
            for(int c:template) if(c==-1) throw new IllegalArgumentException("Marker patch extends outside the image.");
        }
        private int[] patch(Pixels image,double angle){
            int[] p=new int[15]; int i=0;
            for(int r=-1;r<=1;r++) for(int j=-2;j<=2;j++){
                double a=angle+j*.012; double radius=markerRadius+r*.018;
                p[i++]=image.rgb(wheel.x(a,radius),wheel.y(a,radius));
            }
            return p;
        }
        private double cost(Pixels image,double a){
            int[] p=patch(image,a); double sum=0;
            for(int i=0;i<p.length;i++){
                if(p[i]==-1) return 1e9;
                int q=template[i], c=p[i];
                int dr=((q>>16)&255)-((c>>16)&255);
                int dg=((q>>8)&255)-((c>>8)&255);
                int db=(q&255)-(c&255);
                sum+=Math.sqrt((dr*dr+dg*dg+db*db)/3.0);
            }
            return sum/p.length;
        }
        public Match detect(Pixels image){
            double[] costs=new double[bins]; int best=0;
            for(int i=0;i<bins;i++){
                costs[i]=cost(image,i*TAU/bins);
                if(costs[i]<costs[best]) best=i;
            }
            double second=1e9;
            for(int i=0;i<bins;i++){
                int d=Math.abs(i-best); d=Math.min(d,bins-d);
                if(d>10) second=Math.min(second,costs[i]);
            }
            double b=costs[best], left=costs[(best+bins-1)%bins],right=costs[(best+1)%bins];
            double denominator=left-2*b+right;
            double sub=denominator>1e-6?clamp(.5*(left-right)/denominator,-.5,.5):0;
            double quality=clamp((second-b)/35,0,1)*clamp(1-b/65,0,1);
            return new Match(wrap((best+sub)*TAU/bins),quality,b);
        }
    }
    /** Two static cabinet patches, bounded similarity transform, fail closed on ambiguity. */
    public static final class Stabilizer {
        private final Anchor a,b;
        private double aa=1,bb=0,tx=0,ty=0;
        public Stabilizer(Pixels p,float[] x,float[] y){
            if(Math.hypot(x[0]-y[0],x[1]-y[1])<.15)throw new IllegalArgumentException("Choose widely separated cabinet anchors.");
            a=new Anchor(p,x[0],x[1]);b=new Anchor(p,y[0],y[1]);
        }
        public void reset(){a.x=a.ox;a.y=a.oy;b.x=b.ox;b.y=b.oy;aa=1;bb=tx=ty=0;}
        public boolean update(Pixels p){
            double[] u=a.find(p),v=b.find(p);if(u==null||v==null)return false;
            double dx=b.ox-a.ox,dy=b.oy-a.oy,ex=v[0]-u[0],ey=v[1]-u[1],d=dx*dx+dy*dy;
            double c=(ex*dx+ey*dy)/d,s=(ey*dx-ex*dy)/d,scale=Math.hypot(c,s);
            if(scale<.72||scale>1.35||Math.abs(Math.atan2(s,c))>.30)return false;
            aa=c;bb=s;tx=u[0]-aa*a.ox+bb*a.oy;ty=u[1]-bb*a.ox-aa*a.oy;
            a.x=u[0];a.y=u[1];b.x=v[0];b.y=v[1];return true;
        }
        public double x(double x,double y){return aa*x-bb*y+tx;}
        public double y(double x,double y){return bb*x+aa*y+ty;}
        public Pixels corrected(Pixels p){return (x,y)->p.rgb(x(x,y),y(x,y));}
        private static final class Anchor{
            final double ox,oy;double x,y;final int[] t=new int[25];
            Anchor(Pixels p,double x,double y){
                this.x=ox=x;this.y=oy=y;int k=0;double lo=255,hi=0;
                for(int j=-2;j<=2;j++)for(int i=-2;i<=2;i++){
                    int c=p.rgb(x+i*.006,y+j*.006);if(c==-1)throw new IllegalArgumentException("Anchor too near edge.");
                    t[k++]=c;double l=(((c>>16)&255)+((c>>8)&255)+(c&255))/3.0;lo=Math.min(lo,l);hi=Math.max(hi,l);
                }
                if(hi-lo<22)throw new IllegalArgumentException("Choose a high-contrast stationary detail.");
            }
            double cost(Pixels p,double x,double y){
                int k=0;double sum=0;
                for(int j=-2;j<=2;j++)for(int i=-2;i<=2;i++){
                    int c=p.rgb(x+i*.006,y+j*.006),q=t[k++];if(c==-1)return 1e6;
                    sum+=Math.abs(((c>>16)&255)-((q>>16)&255))+Math.abs(((c>>8)&255)-((q>>8)&255))+Math.abs((c&255)-(q&255));
                }
                return sum/75;
            }
            double[] find(Pixels p){
                double best=1e6,bx=x,by=y,second=1e6;
                for(int j=-12;j<=12;j++)for(int i=-12;i<=12;i++){
                    double xx=x+i*.003,yy=y+j*.003,c=cost(p,xx,yy);
                    if(c<best){best=c;bx=xx;by=yy;}
                }
                for(int j=-12;j<=12;j++)for(int i=-12;i<=12;i++){
                    double xx=x+i*.003,yy=y+j*.003;
                    if(Math.hypot(xx-bx,yy-by)>.012)second=Math.min(second,cost(p,xx,yy));
                }
                return best>30||second-best<3?null:new double[]{bx,by};
            }
        }
    }
    public static final class Match {
        public final double angle, quality, error;
        Match(double a,double q,double e){angle=a;quality=q;error=e;}
    }
    /** Experimental appearance-based ball tracking. Search around last visible location;
     * use a high-contrast, unobscured ball and stable camera. Not used for timing cues. */
    public static final class BallTracker {
        private final int[] template = new int[9];
        private final double rx,ry;
        private double x,y;
        public BallTracker(Pixels p,double x,double y,double rx,double ry){
            this.x=x;this.y=y;this.rx=rx;this.ry=ry;
            if(rx<.004||ry<.004||rx>.10||ry>.10)throw new IllegalArgumentException("Select the ball's actual visible edge.");
            int k=0;
            for(int j=-1;j<=1;j++)for(int i=-1;i<=1;i++){
                int c=p.rgb(x+i*rx*.55,y+j*ry*.55);
                if(c==-1)throw new IllegalArgumentException("Ball patch outside image.");
                template[k++]=c;
            }
        }
        private double score(Pixels p,double a,double b){
            int k=0;double sum=0;
            for(int j=-1;j<=1;j++)for(int i=-1;i<=1;i++){
                int c=p.rgb(a+i*rx*.55,b+j*ry*.55),q=template[k++];
                if(c==-1)return 1e9;
                int dr=((c>>16)&255)-((q>>16)&255),dg=((c>>8)&255)-((q>>8)&255),db=(c&255)-(q&255);
                sum+=Math.sqrt((dr*dr+dg*dg+db*db)/3.0);
            }
            return sum/9;
        }
        public BallMatch detect(Pixels p){
            double bx=x,by=y,best=score(p,x,y),second=1e9;
            double sx=Math.max(.004,rx*.55),sy=Math.max(.004,ry*.55);
            for(int j=-16;j<=16;j++)for(int i=-16;i<=16;i++){
                double a=x+i*sx,b=y+j*sy,c=score(p,a,b);
                if(c<best){best=c;bx=a;by=b;}
            }
            for(int j=-16;j<=16;j++)for(int i=-16;i<=16;i++){
                double a=x+i*sx,b=y+j*sy;
                if(Math.hypot((a-bx)/rx,(b-by)/ry)>2.5)second=Math.min(second,score(p,a,b));
            }
            double q=clamp((second-best)/30,0,1)*clamp(1-best/60,0,1);
            if(q>=.35){x=bx;y=by;}
            return new BallMatch(bx,by,q);
        }
    }
    public static final class BallMatch {
        public final double x,y,quality;
        BallMatch(double x,double y,double quality){this.x=x;this.y=y;this.quality=quality;}
    }
    private static final class Point {
        final double t,a,q;
        Point(double t,double a,double q){this.t=t;this.a=a;this.q=q;}
    }
    public static final class Estimate {
        public final double t,angle,omega,rpm,residual,omegaError,quality,span;
        public final int samples;
        Estimate(double t,double a,double w,double sigma,double err,double q,double span,int n){
            this.t=t;angle=wrap(a);omega=w;rpm=Math.abs(w)*60/TAU;residual=sigma;omegaError=err;quality=q;this.span=span;samples=n;
        }
        public boolean reliable(){return samples>=8 && span>=.40 && Math.abs(omega)>=.15 && residual<=.12 && quality>=.55;}
    }
    public static final class Estimator {
        private final ArrayDeque<Point> points=new ArrayDeque<>();
        public void clear(){points.clear();}
        public Estimate add(double t,double angle,double quality){
            if(!Double.isFinite(t)||!Double.isFinite(angle)||!Double.isFinite(quality)||quality<.25) return null;
            Point last=points.peekLast();
            if(last!=null && t<=last.t) return null;
            if(last!=null && t-last.t>.30){clear();last=null;}
            double unwrapped=last==null?angle:last.a+signed(angle-last.a);
            // Reject implausible discontinuities. Assumes < a half turn between observed frames.
            if(last!=null && Math.abs(unwrapped-last.a)/(t-last.t)>80){clear();unwrapped=angle;}
            points.add(new Point(t,unwrapped,quality));
            while(points.size()>120 || (points.peekFirst()!=null && t-points.peekFirst().t>1.5))points.removeFirst();
            return fit();
        }
        public Estimate fit(){
            int n=points.size(); if(n<3)return null;
            Point last=points.peekLast(), first=points.peekFirst();
            double st=0,sa=0,sq=0;
            for(Point p:points){st+=p.t-last.t;sa+=p.a;sq+=p.q;}
            double mt=st/n,ma=sa/n, xx=0,xy=0;
            for(Point p:points){double x=p.t-last.t-mt;xx+=x*x;xy+=x*(p.a-ma);}
            if(xx<1e-8)return null;
            double w=xy/xx,a=ma-w*mt,ss=0;
            for(Point p:points){double e=p.a-(a+w*(p.t-last.t));ss+=e*e;}
            double sigma=Math.sqrt(ss/Math.max(1,n-2));
            return new Estimate(last.t,a,w,sigma,Math.sqrt(sigma*sigma/xx),sq/n,last.t-first.t,n);
        }
    }
    public static final class Prediction {
        public final double untilPress,period,halfWindow,uncertainty;
        public final boolean usable;
        Prediction(double t,double p,double h,double u,boolean ok){untilPress=t;period=p;halfWindow=h;uncertainty=u;usable=ok;}
    }
    /**
     * Constant-speed projection. delay is measured press-to-wheel contact;
     * age is elapsed time since image exposure and reaction is optional user lead.
     * uncertainty is a model-based estimate, not probability of winning.
     */
    public static Prediction predict(Estimate e,double target,double delay,double delayStd,double age,double reaction,double halfWidth){
        if(e==null || !e.reliable() || !Double.isFinite(delay) || delay<0 || delayStd<0 || age<0 || age>.5 || reaction<0 || halfWidth<=0)
            return null;
        double speed=Math.abs(e.omega),period=TAU/speed;
        double phase=wrap(Math.signum(e.omega)*(target-e.angle));
        double totalLead=delay+age+reaction;
        double wait=((phase/speed-totalLead)%period+period)%period;
        double horizon=totalLead+wait;
        double errorRad=Math.hypot(e.residual,Math.hypot(e.omegaError*horizon,speed*delayStd));
        double uncertainty=2*errorRad/speed,window=halfWidth/speed;
        return new Prediction(wait,period,window,uncertainty,uncertainty<window && horizon<4);
    }

    public static final class Delays {
        private final List<Double> values = new ArrayList<>();
        public boolean add(double seconds){
            if(!Double.isFinite(seconds)||seconds<=0||seconds>10)return false;
            values.add(seconds);return true;
        }
        public int count(){return values.size();}
        public double mean(){double s=0;for(double v:values)s+=v;return values.isEmpty()?Double.NaN:s/values.size();}
        public double std(){if(values.size()<2)return Double.NaN;double m=mean(),s=0;for(double v:values)s+=(v-m)*(v-m);return Math.sqrt(s/(values.size()-1));}
    }
}
