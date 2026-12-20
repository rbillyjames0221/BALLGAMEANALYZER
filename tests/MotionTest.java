package com.ballgame.analyzer;

public final class MotionTest{
    static void check(boolean pass,String name){if(!pass)throw new AssertionError(name);System.out.println("PASS "+name);}
    static Motion.Estimate simulate(double omega){
        Motion.Estimator e=new Motion.Estimator();Motion.Estimate result=null;
        for(int i=0;i<=60;i++)result=e.add(i/60.0,Motion.wrap(5.9+omega*i/60.0),.96);
        return result;
    }
    public static void main(String[] args){
        Motion.Estimate cw=simulate(4.1), ccw=simulate(-4.1);
        check(cw.reliable()&&Math.abs(cw.omega-4.1)<1e-8,"clockwise phase unwrap and speed");
        check(ccw.reliable()&&Math.abs(ccw.omega+4.1)<1e-8,"counterclockwise phase unwrap and speed");
        for(Motion.Estimate e:new Motion.Estimate[]{cw,ccw}){
            double target=1.7,delay=.28,age=.035,reaction=.10;
            Motion.Prediction p=Motion.predict(e,target,delay,.003,age,reaction,.15);
            check(p!=null&&p.usable&&Math.abs(Motion.signed(e.angle+e.omega*(p.untilPress+delay+age+reaction)-target))<1e-8,"arrival projection with delay, lag and reaction");
            check(p.untilPress>=0&&p.untilPress<p.period,"wait lies within one revolution");
            check(!Motion.predict(e,target,delay,.5,age,reaction,.15).usable,"uncertainty prevents narrow-window cue");
        }
        Motion.Estimator stale=new Motion.Estimator();
        for(int i=0;i<=60;i++)stale.add(i/60.0,i/60.0,.9);
        check(stale.add(2,2,.9)==null,"tracking gap resets fit");
        Motion.Wheel w=new Motion.Wheel(.5,.5,.36,.06,-.02,.22);
        check(Math.abs(Motion.signed(w.angle(w.x(1.3,1),w.y(1.3,1))-1.3))<1e-8,"affine ellipse inverse");
        Motion.Wheel projective=Motion.Wheel.projective(new float[]{.82f,.60f},new float[]{.50f,.88f},new float[]{.18f,.60f},new float[]{.50f,.35f});
        for(double a=0;a<Motion.TAU;a+=.2){
            double x=projective.x(a,.62),y=projective.y(a,.62);
            if(Math.abs(Motion.signed(projective.angle(x,y)-a))>1e-8||Math.abs(projective.radius(x,y)-.62)>1e-8)throw new AssertionError("projective inner ring round trip");
        }
        check(true,"projective perspective and inner ring round trip");
        Motion.Pixels first=ring(w,.9,false),next=ring(w,2.0,false),ambiguous=ring(w,2.0,true);
        Motion.Tracker tracker=new Motion.Tracker(w,first,.9);
        Motion.Match m=tracker.detect(next);
        check(Math.abs(Motion.signed(m.angle-2.0))<.05&&m.quality>.55,"synthetic distinct marker tracking");
        check(tracker.detect(ambiguous).quality<.25,"ambiguous marker rejected");
        Motion.Delays times=new Motion.Delays();times.add(.28);times.add(.30);times.add(.32);
        check(Math.abs(times.mean()-.30)<1e-8&&Math.abs(times.std()-.02)<1e-8&&!times.add(-1),"trial delay statistics");
        check(Motion.predict(cw,1,.3,.01,.6,0,.1)==null,"stale live frame disables prediction");
        Motion.BallTracker ball=new Motion.BallTracker(ballScene(.4,.3),.4,.3,.02,.02);
        Motion.BallMatch bm=ball.detect(ballScene(.45,.34));
        check(bm.quality>=.35&&Math.hypot(bm.x-.45,bm.y-.34)<.015,"experimental ball tracking");
        check(ball.detect((x,y)->0x203040).quality<.35,"ball disappearance is rejected");
        System.out.println("All motion tests passed.");
    }
    static Motion.Pixels ballScene(double cx,double cy){
        return (x,y)->Math.hypot(x-cx,y-cy)<.018?0xeeeeaa:0x203040;
    }
    static Motion.Pixels ring(Motion.Wheel w,double angle,boolean ambiguous){
        return (x,y)->{
            double a=w.angle(x,y);
            boolean marker=Math.abs(Motion.signed(a-angle))<.055||ambiguous&&Math.abs(Motion.signed(a-angle-Math.PI))<.055;
            return marker?0xffcc44:0x203040;
        };
    }
}
