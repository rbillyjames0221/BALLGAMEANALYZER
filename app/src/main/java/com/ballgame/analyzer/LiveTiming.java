package com.ballgame.analyzer;
import java.io.*;
import java.util.*;

/** Machine-specific phase learning from confirmed successful recordings. */
public final class LiveTiming {
    static final int MAGIC=0x42474134,DIM=40*24*3;
    public static final class Match {
        public final double phase,quality;
        Match(double p,double q){phase=p;quality=q;}
    }
    public static final class Profile {
        final double period,target;
        final double[] phases;final float[][] features;
        final ArrayList<String> hashes=new ArrayList<>();
        final ArrayList<Double> values=new ArrayList<>();
        final Motion.Delays delays=new Motion.Delays();
        Profile(double p,double t,double[] a,float[][] f){period=p;target=t;phases=a;features=f;}
        public int trials(){return hashes.size();}
        public double delay(){return delays.mean();}
        public double deviation(){return trials()>1?Math.max(.035,delays.std()):.075;}
        void add(String hash,double d){hashes.add(hash);values.add(d);delays.add(d);}
        public Match match(float[] f){
            if(f==null||f.length!=DIM)return null;
            double[] costs=new double[phases.length];int best=0;
            for(int i=0;i<phases.length;i++){
                double c=0;for(int j=0;j<DIM;j++){double e=f[j]-features[i][j];c+=e*e;}
                costs[i]=c/DIM;if(costs[i]<costs[best])best=i;
            }
            double second=Double.POSITIVE_INFINITY;
            for(int i=0;i<phases.length;i++)if(Math.abs(Motion.signed(phases[i]-phases[best]))>.4*Motion.TAU/period)second=Math.min(second,costs[i]);
            double gap=second-costs[best];
            if(!Double.isFinite(gap)||costs[best]>.85||gap<.10)return null;
            return new Match(phases[best],Motion.clamp(1-costs[best]/1.2,0,1)*Motion.clamp(gap/.24,0,1));
        }
        public Match match(int[] rgb){
            AutoAnalyzer.Box box=AutoAnalyzer.wheel(rgb);
            return box==null?null:match(AutoAnalyzer.signature(rgb,box));
        }
        public void save(File file)throws IOException{
            File tmp=new File(file.getParentFile(),file.getName()+".tmp");
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))){
                out.writeInt(MAGIC);out.writeDouble(period);out.writeDouble(target);out.writeInt(phases.length);
                for(int i=0;i<phases.length;i++){out.writeDouble(phases[i]);for(float f:features[i])out.writeFloat(f);}
                out.writeInt(trials());for(int i=0;i<trials();i++){out.writeUTF(hashes.get(i));out.writeDouble(values.get(i));}
            }
            if(!tmp.renameTo(file)){tmp.delete();throw new IOException("Cannot save reference profile");}
        }
        public static Profile load(File file)throws IOException{
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
                if(in.readInt()!=MAGIC)throw new IOException("Invalid reference file");
                double p=in.readDouble(),target=in.readDouble();int n=in.readInt();
                if(!Double.isFinite(p)||p<3||p>12||!Double.isFinite(target)||n<35||n>240)throw new IOException("Invalid reference geometry");
                double[] phases=new double[n];float[][] features=new float[n][DIM];
                for(int i=0;i<n;i++){
                    phases[i]=in.readDouble();if(!Double.isFinite(phases[i]))throw new IOException("Invalid phase");
                    for(int j=0;j<DIM;j++){features[i][j]=in.readFloat();if(!Float.isFinite(features[i][j]))throw new IOException("Invalid feature");}
                }
                Profile profile=new Profile(p,target,phases,features);int trials=in.readInt();
                if(trials<1||trials>100)throw new IOException("Invalid trial count");
                for(int i=0;i<trials;i++){String hash=in.readUTF();double d=in.readDouble();if(!Double.isFinite(d)||d<.1||d>3||profile.hashes.contains(hash))throw new IOException("Invalid trial");profile.add(hash,d);}
                return profile;
            }
        }
    }
    static double measuredDelay(AutoAnalyzer.Result r){
        double d=r.nearWheel-r.press;
        if(!Double.isFinite(d)||d<.1||d>3||r.pathFrames<5||!r.redRimCandidate)throw new IllegalArgumentException("No clear press, descending ball and red prize marking. Use a clearer successful recording.");
        return d;
    }
    public static Profile learn(AutoAnalyzer analyzer,AutoAnalyzer.Result r,String hash){
        double d=measuredDelay(r),p=r.period;
        if(!Double.isFinite(p)||p<3||p>12||analyzer.samples.size()<45)throw new IllegalArgumentException("Need one clear full wheel rotation in the successful video.");
        ArrayList<AutoAnalyzer.Sample> s=analyzer.samples;
        double start=s.get(0).t;ArrayList<Double> angles=new ArrayList<>();ArrayList<float[]> f=new ArrayList<>();
        for(AutoAnalyzer.Sample v:s){
            if(v.t-start>=p)break;
            angles.add(Motion.wrap((v.t-r.press)*Motion.TAU/p));f.add(v.f);
        }
        if(f.size()<35||s.get(f.size()-1).t-start<p-.25)throw new IllegalArgumentException("Reference does not cover a full rotation.");
        for(int i=1;i<f.size();i++)if(s.get(i).t-s.get(i-1).t>.25)throw new IllegalArgumentException("Reference wheel tracking has gaps.");
        double[] phases=new double[f.size()];for(int i=0;i<phases.length;i++)phases[i]=angles.get(i);
        Profile profile=new Profile(p,Motion.wrap(d*Motion.TAU/p),phases,f.toArray(new float[0][]));
        profile.add(hash,d);return profile;
    }
    public static void validate(Profile p,AutoAnalyzer analyzer,AutoAnalyzer.Result r,String hash){
        if(p.hashes.contains(hash))throw new IllegalArgumentException("This recording is already saved. Use another round.");
        if(p.trials()>=100)throw new IllegalArgumentException("Reference has reached its trial limit.");
        double d=measuredDelay(r);
        if(!Double.isFinite(r.period)||Math.abs(r.period-p.period)>p.period*.15)throw new IllegalArgumentException("Wheel speed differs too much or is not measurable.");
        AutoAnalyzer.Sample near=null;double best=Double.POSITIVE_INFINITY;
        for(AutoAnalyzer.Sample s:analyzer.samples){double dt=Math.abs(s.t-r.nearWheel);if(dt<best){best=dt;near=s;}}
        Match match=near==null?null:p.match(near.f);
        if(match==null||best>.10||Math.abs(Motion.signed(match.phase-p.target))*p.period/Motion.TAU>.20)throw new IllegalArgumentException("Landing phase could not be matched. Keep the same camera angle.");
        if(Math.abs(d-p.delay())>.20)throw new IllegalArgumentException("Observed delay differs too much. Recheck machine behavior.");
        p.add(hash,d);
    }
    public static final class Reading {
        public final Match match;public final Motion.Estimate fit;public final Motion.Prediction prediction;public final boolean cueEligible;
        Reading(Match m,Motion.Estimate e,Motion.Prediction p,boolean cue){match=m;fit=e;prediction=p;cueEligible=cue;}
    }
    public static final class Tracker {
        private final Profile profile;private final Motion.Estimator estimator=new Motion.Estimator();private double last=Double.NaN;
        public Tracker(Profile p){profile=p;}
        public Reading update(int[] rgb,double t,double age,double reaction,boolean measured){
            Match m=profile.match(rgb);
            if(m==null||m.quality<.55||!Double.isFinite(age)||age<0||age>.25){estimator.clear();last=Double.NaN;return new Reading(m,null,null,false);}
            if(Double.isFinite(last)&&t-last>.20)estimator.clear();last=t;
            Motion.Estimate e=estimator.add(t,m.phase,m.quality);
            if(e==null||!e.reliable()||e.omega<=0||Math.abs(e.rpm-60/profile.period)>60/profile.period*.18)return new Reading(m,e,null,false);
            // 150 ms is a practice tolerance, NOT a measured physical hole window.
            double sd=Math.hypot(profile.deviation(),.035);
            Motion.Prediction p=Motion.predict(e,profile.target,profile.delay(),sd,age,reaction,Math.abs(e.omega)*.15);
            boolean cue=p!=null&&p.usable&&profile.trials()>=3&&measured&&p.uncertainty<.15;
            return new Reading(m,e,p,cue);
        }
    }
}
