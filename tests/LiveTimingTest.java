package com.ballgame.analyzer;
import java.util.*;
import java.io.*;
public class LiveTimingTest {
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);System.out.println("PASS "+name);}
    static int[] wheel(double time){
        int[] rgb=new int[360*640];Arrays.fill(rgb,0x203040);
        for(int y=350;y<510;y++)for(int x=45;x<305;x++)rgb[y*360+x]=0xe8e5e0;
        for(int j=0;j<9;j++){
            double phase=time/6*2*Math.PI+j*2*Math.PI/9;
            int cx=(int)(175+95*Math.cos(phase)),cy=(int)(430+58*Math.sin(phase));
            int color=j==0?0xdd3344:j%3==0?0x2255aa:j%3==1?0x338855:0xdca030;
            for(int y=cy-7;y<=cy+7;y++)for(int x=cx-9;x<=cx+9;x++)if(Math.hypot((x-cx)/1.3,y-cy)<7)rgb[y*360+x]=color;
        }
        return rgb;
    }
    public static void main(String[] args)throws Exception{
        AutoAnalyzer a=new AutoAnalyzer();for(int i=0;i<240;i++)a.add(wheel(i/30.0),i/30.0);
        AutoAnalyzer.Result r=a.finish();r.press=2;r.nearWheel=2.9;r.pathFrames=14;r.redRimCandidate=true;
        LiveTiming.Profile p=LiveTiming.learn(a,r,"first");
        check(p.trials()==1&&Math.abs(p.delay()-.9)<1e-8,"learn successful reference");
        LiveTiming.Match match=p.match(wheel(3.0));
        check(match!=null&&Math.abs(Motion.signed(match.phase-Motion.TAU/6))<.12,"reference phase match");
        int[] empty=new int[360*640];check(p.match(empty)==null,"missing wheel rejected");
        LiveTiming.Tracker tracker=new LiveTiming.Tracker(p);LiveTiming.Reading reading=null;
        for(int i=0;i<50;i++)reading=tracker.update(wheel(i/30.0),i/30.0,.03,.2,true);
        check(reading!=null&&reading.prediction!=null&&!reading.cueEligible,"single trial countdown only");
        check(tracker.update(empty,2,.03,.2,true).prediction==null,"tracking loss clears prediction");
        boolean duplicate=false;try{LiveTiming.validate(p,a,r,"first");}catch(IllegalArgumentException e){duplicate=true;}
        check(duplicate,"duplicate reference rejected");
        LiveTiming.validate(p,a,r,"second");LiveTiming.validate(p,a,r,"third");
        check(p.trials()==3,"distinct consistent trial identifiers recorded");
        LiveTiming.Tracker calibrated=new LiveTiming.Tracker(p);
        boolean eligible=false,withoutReaction=false;
        for(int i=0;i<100;i++){
            LiveTiming.Reading rr=calibrated.update(wheel(i/30.0),i/30.0,.03,.2,true);
            eligible|=rr.cueEligible;
        }
        check(eligible,"practice cue eligibility with consistent trials and measured reaction");
        LiveTiming.Tracker unmeasured=new LiveTiming.Tracker(p);
        for(int i=0;i<100;i++)withoutReaction|=unmeasured.update(wheel(i/30.0),i/30.0,.03,.2,false).cueEligible;
        check(!withoutReaction,"reaction test required for practice cue");
        File dir=new File(System.getProperty("java.io.tmpdir"),"bga-test-"+System.nanoTime());dir.mkdirs();File file=new File(dir,"profile.bin");
        p.save(file);LiveTiming.Profile loaded=LiveTiming.Profile.load(file);
        check(loaded.trials()==3&&loaded.match(wheel(3))!=null,"profile persists and reloads");
        file.delete();dir.delete();
        check(new LiveTiming.Tracker(loaded).update(wheel(0),0,Double.NaN,.2,true).prediction==null,"unknown camera clock suppresses prediction");
    }
}
