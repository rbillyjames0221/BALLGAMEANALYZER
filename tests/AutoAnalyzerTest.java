package com.ballgame.analyzer;
import java.util.Arrays;
public class AutoAnalyzerTest{
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);System.out.println("PASS "+msg);}
    public static void main(String[] args){
        int[] rgb=new int[AutoAnalyzer.W*AutoAnalyzer.H];Arrays.fill(rgb,0x203040);
        check(AutoAnalyzer.wheel(rgb)==null,"reject missing wheel");
        for(int y=350;y<510;y++)for(int x=45;x<305;x++)rgb[y*360+x]=0xe8e5e0;
        AutoAnalyzer.Box q=AutoAnalyzer.wheel(rgb);
        check(q!=null&&Math.abs(q.t-350)<6&&Math.abs(q.b-510)<6,"automatic bright wheel bounds");
        AutoAnalyzer a=new AutoAnalyzer();
        for(int i=0;i<20;i++)a.add(rgb,i/30.0);
        AutoAnalyzer.Result r=a.finish();
        check(r.frames==20&&r.wheelFrames==20&&!Double.isFinite(r.period)&&!Double.isFinite(r.press),"short static video withholds unsupported measurements");
        AutoAnalyzer repeat=new AutoAnalyzer();
        for(int i=0;i<270;i++){
            int[] f=rgb.clone();double angle=i/30.0*2*Math.PI/6;
            for(int j=0;j<9;j++){
                double phase=angle+j*2*Math.PI/9;
                int cx=(int)(175+95*Math.cos(phase)),cy=(int)(430+58*Math.sin(phase));
                int color=j==0?0xdd3344:j%3==0?0x2255aa:j%3==1?0x338855:0xdca030;
                for(int y=cy-7;y<=cy+7;y++)for(int x=cx-9;x<=cx+9;x++)if(Math.hypot((x-cx)/1.3,y-cy)<7)f[y*360+x]=color;
            }
            repeat.add(f,i/30.0);
        }
        AutoAnalyzer.Result rr=repeat.finish();
        check(Double.isFinite(rr.period)&&Math.abs(rr.period-6)<.15,"automatic period from repeated rotating texture");
        AutoAnalyzer ball=new AutoAnalyzer();
        for(int i=0;i<45;i++){
            int[] f=rgb.clone();
            if(i<12)for(int y=550;y<585;y++)for(int x=165;x<195;x++)f[y*360+x]=0x0088ff;
            if(i>=22&&i<=34){
                int cy=65+(i-22)*23;
                for(int y=cy-9;y<=cy+9;y++)for(int x=165;x<=185;x++)if(Math.hypot(x-175,y-cy)<9)f[y*360+x]=0xff922a;
            }
            ball.add(f,i/30.0);
        }
        AutoAnalyzer.Result br=ball.finish();
        check(Double.isFinite(br.firstBall)&&br.pathFrames>=5&&Double.isFinite(br.nearWheel),"descending orange ball chain");
        check(Double.isFinite(br.press)&&Math.abs(br.press-.4)<.04,"button occlusion candidate");
    }
}
