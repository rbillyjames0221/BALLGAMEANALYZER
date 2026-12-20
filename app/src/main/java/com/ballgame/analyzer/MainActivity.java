package com.ballgame.analyzer;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MainActivity extends Activity {
    private static final int OPEN=10, SAVE=11, CAMERA=12, AUTO_OPEN=13, AUTO_CAMERA=14, LEARN_OPEN=15, TIMING_CAMERA=16;
    private static final int BG=0xff101820, PANEL=0xff1c2934, LINE=0xff324651, INK=0xffedf5f4, MUTED=0xffa0b5bf, MINT=0xff50dfc2, GOLD=0xffffcf6e;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final AtomicBoolean cameraPending=new AtomicBoolean();
    private final Motion.Estimator estimator=new Motion.Estimator();
    private final Motion.Delays delays=new Motion.Delays();
    private final ArrayList<float[]> taps=new ArrayList<>();
    private final StringBuilder csv=new StringBuilder("session,source,kind,time_s,angle_deg,rpm,tracking_quality,fit_residual_deg,delay_s,predicted_wait_s,uncertainty_s,ball_x,ball_y,ball_match,note\n");
    private int generation,sessionNo,csvRows,calStage=-1, sourceWidth,sourceHeight, ballStage=-1;
    private boolean live,demo,frozen,demoPlay, cuesArmed=false, awaitingOutcome;
    private long demoStart, lastCueNanos;
    private double cueAngle=Double.NaN;
    private boolean cueAngleUsable;
    private double timestamp,press=Double.NaN,release=Double.NaN,dropAngle,markerAngle=Double.NaN,previousWait=Double.NaN;
    private Bitmap image;
    private Motion.Wheel wheel;
    private Motion.Tracker tracker;
    private Motion.Stabilizer stabilizer;
    private double targetRadius=1,dropRadius=1,markerOffset=0;
    private boolean stableFrame=true;
    private Motion.BallTracker ballTracker;
    private Motion.BallMatch ballMatch;
    private float ballX,ballY;
    private double lastBallX,lastBallY,lastBallTime=Double.NaN;
    private final ArrayDeque<float[]> ballTrail=new ArrayDeque<>();
    private TextView ballText;
    private Motion.Estimate estimate;
    private FrameSource.Video video;
    private FrameSource.Video autoVideo;
    private FrameSource.Camera autoCamera;
    private TextView autoStatus,autoResult;
    private ImageView autoPreview;
    private LinearLayout advanced;
    private int autoGeneration;
    private AutoAnalyzer.Result lastAuto;
    private LiveTiming.Profile timingProfile;
    private TextView timingStatus,timingCountdown;
    private ImageView timingPreview;
    private Switch timingSound;
    private double reactionSeconds=.20;
    private boolean reactionMeasured=false;
    private boolean timingRunning=false;
    private long lastTimingUi=0;
    private final Runnable timingWatchdog=new Runnable(){public void run(){if(!timingRunning)return;if(SystemClock.elapsedRealtimeNanos()-lastTimingUi>300_000_000L){timingCountdown.setText("WAIT");timingCountdown.setTextColor(GOLD);timingStatus.setText("Waiting for fresh camera frames.");}ui.postDelayed(this,150);}};
    private final AtomicBoolean timingUiPending=new AtomicBoolean();
    private final ArrayList<Double> reactionSamples=new ArrayList<>();
    private FrameSource.Camera camera;
    private Uri videoUri;
    private WheelView viewport;
    private TextView source,status,frameText,rpmText,phaseText,qualityText,windowText,waitText,detail,history,guide;
    private EditText delayInput, deviationInput, reactionInput, widthInput, extraInput;
    private Switch cueSwitch;
    private Button playButton;
    private ToneGenerator tone;
    private final Runnable demoTicker=new Runnable(){
        @Override public void run(){
            if(!demo)return;
            if(demoPlay&&!frozen){
                double t=(SystemClock.elapsedRealtimeNanos()-demoStart)/1e9;
                Bitmap bm=demoFrame(t);
                if(tracker==null)configureDemo(bm,t);
                onFrame(bm,t,SystemClock.elapsedRealtimeNanos(),SystemClock.elapsedRealtimeNanos());
            }
            ui.postDelayed(this,33);
        }
    };
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();loadTimingProfile();setStatus("Import a video or open the rear camera. Try Demo to test the workflow.");
        restoreDelays();
    }
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,int round){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(round));return d;}
    private TextView label(String v,int size,int color){TextView t=new TextView(this);t.setText(v);t.setTextSize(size);t.setTextColor(color);return t;}
    private TextView heading(String v){TextView t=label(v,17,INK);t.setTypeface(null,Typeface.BOLD);return t;}
    private LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void spacer(LinearLayout l,int size){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(size)));}
    private LinearLayout card(LinearLayout root){LinearLayout l=vertical();l.setBackground(shape(PANEL,16));l.setPadding(dp(14),dp(12),dp(14),dp(12));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(12);root.addView(l,p);return l;}
    private Button button(String text,Runnable action,boolean primary){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextSize(13);b.setTextColor(primary?BG:INK);b.setBackground(shape(primary?MINT:LINE,10));b.setMinHeight(dp(44));b.setPadding(dp(7),dp(7),dp(7),dp(7));b.setOnClickListener(v->action.run());return b;
    }
    private void addButton(LinearLayout r,Button b){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(46),1);p.setMargins(dp(3),dp(4),dp(3),dp(4));r.addView(b,p);}
    private void addRow(LinearLayout l,Button... buttons){LinearLayout r=horizontal();for(Button b:buttons)addButton(r,b);l.addView(r);}
    private TextView metric(LinearLayout row,String caption){LinearLayout c=vertical();c.setPadding(dp(4),dp(7),dp(4),dp(7));row.addView(c,new LinearLayout.LayoutParams(0,-2,1));c.addView(label(caption,12,MUTED));TextView value=label("—",20,INK);value.setTypeface(null,Typeface.BOLD);c.addView(value);return value;}
    private EditText field(LinearLayout p,String title,String initial){
        LinearLayout l=vertical();LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(3),0,dp(3),0);p.addView(l,lp);l.addView(label(title,12,MUTED));
        EditText e=new EditText(this);e.setSingleLine(true);e.setTextSize(15);e.setTextColor(INK);e.setHintTextColor(MUTED);e.setHint("Required");e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);e.setText(initial);l.addView(e);return e;
    }
    private void buildUi(){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout root=vertical();root.setPadding(dp(14),dp(16),dp(14),dp(24));scroll.addView(root);setContentView(scroll);
        TextView title=label("Ball Game Analyzer",26,INK);title.setTypeface(null,Typeface.BOLD);root.addView(title);
        source=label("NO SOURCE  •  OFFLINE",12,MINT);root.addView(source);spacer(root,12);
        LinearLayout timing=card(root);
        timing.addView(heading("Live timing • experimental"));
        timing.addView(label("1. Learn a successful video. 2. Point camera at the same machine. 3. Watch the estimated countdown.",13,MUTED));
        addRow(timing,button("Learn jackpot video",this::chooseLearn,true),button("Start live timing",this::requestTimingCamera,true));
        addRow(timing,button("Reaction test",this::reactionTest,false),button("Reset reference",this::resetTimingProfile,false));
        timingStatus=label("No successful reference learned yet.",13,MUTED);timing.addView(timingStatus);
        timingCountdown=label("—",36,MINT);timingCountdown.setTypeface(null,Typeface.BOLD);timing.addView(timingCountdown);
        timingPreview=new ImageView(this);timingPreview.setAdjustViewBounds(true);timingPreview.setVisibility(View.GONE);timing.addView(timingPreview,new LinearLayout.LayoutParams(-1,dp(220)));
        timingSound=new Switch(this);timingSound.setText("Practice beep / vibration (3 confirmed videos + reaction test)");timingSound.setTextColor(INK);timing.addView(timingSound);
        addRow(timing,button("Stop live timing",this::cancelAuto,false));
        timing.addView(label("Experimental estimate, not a guaranteed jackpot. Stop if tracking is lost.",12,GOLD));
        LinearLayout automatic=card(root);
        automatic.addView(heading("Automatic video analysis"));
        automatic.addView(label("Choose a recording of the same type of machine. No manual calibration required. Keep the wheel, tube and button visible.",13,MUTED));
        addRow(automatic,button("Analyze video",this::chooseAuto,true),button("Live scan",this::requestAutoCamera,false));
        addRow(automatic,button("Saved reports",this::showAutoHistory,false),button("Cancel",this::cancelAuto,false));
        autoStatus=label("Ready • on-device • first 30 seconds",13,MINT);automatic.addView(autoStatus);
        autoPreview=new ImageView(this);autoPreview.setAdjustViewBounds(true);autoPreview.setVisibility(View.GONE);automatic.addView(autoPreview,new LinearLayout.LayoutParams(-1,dp(210)));
        autoResult=label("Your measurements will appear here.",15,INK);automatic.addView(autoResult);
        Button toggle=button("Advanced settings / manual calibration",()->advanced.setVisibility(advanced.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE),false);
        root.addView(toggle,new LinearLayout.LayoutParams(-1,dp(48)));
        advanced=vertical();advanced.setVisibility(View.GONE);root.addView(advanced);root=advanced;
        addRow(root,button("Import video",this::chooseVideo,true),button("Live camera",this::requestCamera,false),button("Demo",this::startDemo,false));
        LinearLayout preview=card(root);
        guide=label("Wheel calibration",14,MINT);preview.addView(guide);
        viewport=new WheelView();preview.addView(viewport,new LinearLayout.LayoutParams(-1,dp(310)));
        frameText=label("No frame",12,MUTED);preview.addView(frameText);
        addRow(preview,button("Calibrate",this::startCalibration,true),button("Cancel / reset",this::resetCalibration,false));
        addRow(preview,button("Skip anchors",this::skipAnchors,false),button("Reference trial",this::referenceTrial,false));
        playButton=button("Play / track",this::togglePlay,true);
        addRow(preview,playButton,button("Next frame",this::stepFrame,false),button("Rewind",this::rewind,false));
        addRow(preview,button("Track ball (beta)",this::calibrateBall,false),button("Clear ball",this::clearBall,false));
        ballText=label("Optional ball tracking not calibrated.",12,MUTED);preview.addView(ballText);
        status=label("",13,MUTED);preview.addView(status);
        LinearLayout measurements=card(root);measurements.addView(heading("Wheel motion"));
        LinearLayout r=horizontal();rpmText=metric(r,"Wheel speed");phaseText=metric(r,"Marker angle");qualityText=metric(r,"Match quality");measurements.addView(r);
        detail=label("Waiting for calibrated motion.",13,MUTED);measurements.addView(detail);
        LinearLayout predict=card(root);predict.addView(heading("Timing estimate"));
        waitText=label("—",32,MINT);waitText.setTypeface(null,Typeface.BOLD);predict.addView(waitText);
        windowText=label("Calibrate and enter a measured press-to-contact delay.",13,MUTED);predict.addView(windowText);
        TextView warning=label("Model estimate only. Ball bounce, changes in speed, and machine-controlled outcomes can invalidate it. Not a win probability.",12,GOLD);predict.addView(warning);
        LinearLayout config=card(root);config.addView(heading("Timing calibration"));
        config.addView(label("Pause a recording, then mark the press and first wheel contact in successive frames. Repeat with different trials.",13,MUTED));
        addRow(config,button("Mark press",()->mark("press"),false),button("Mark release",()->mark("release"),false),button("Mark contact",()->mark("contact"),true));
        LinearLayout row=horizontal();delayInput=field(row,"Press → contact (ms)","");deviationInput=field(row,"Delay uncertainty (ms)","");config.addView(row);
        row=horizontal();reactionInput=field(row,"Reaction lead (ms)","0");widthInput=field(row,"Hole half-width (°)","5");extraInput=field(row,"Extra camera lag (ms)","0");config.addView(row);
        config.addView(label("Use measured delay variation; set half-width to half of the wheel angle over which the ball can enter the hole. Extra lag covers unmeasured processing / cue lag.",12,MUTED));
        cueSwitch=new Switch(this);cueSwitch.setText("Enable audio/vibration cue (live only)");cueSwitch.setTextColor(INK);cueSwitch.setChecked(false);config.addView(cueSwitch);
        cueSwitch.setOnCheckedChangeListener((b,c)->{cuesArmed=c;previousWait=Double.NaN;});
        LinearLayout logs=card(root);logs.addView(heading("Trial log"));
        history=label("No measured trials yet.",13,MUTED);logs.addView(history);
        addRow(logs,button("Jackpot observed",()->outcome(true),false),button("Other outcome",()->outcome(false),false));
        addRow(logs,button("Export CSV",this::exportCsv,true),button("Clear trials",this::clearTrials,false));
        logs.addView(label("CSV includes recorded samples and manually labeled events. No videos are uploaded.",12,MUTED));
    }
    private void setStatus(String s){status.setText(s);}
    private void chooseAuto(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("video/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,AUTO_OPEN);
    }
    private void cancelAuto(){
        autoGeneration++;if(autoVideo!=null){autoVideo.close();autoVideo=null;}
        if(autoCamera!=null){autoCamera.close();autoCamera=null;}
        if(autoStatus!=null)autoStatus.setText("Analysis stopped.");
        timingRunning=false;ui.removeCallbacks(timingWatchdog);
        if(timingCountdown!=null){timingCountdown.setText("—");timingPreview.setVisibility(View.GONE);refreshTimingStatus();}
    }
    private void startAuto(Uri uri){startAuto(uri,false);}
    private void startAuto(Uri uri,boolean learn){
        cancelAuto();stopSource();lastAuto=null;
        final int id=autoGeneration;final AutoAnalyzer analyzer=new AutoAnalyzer();
        autoStatus.setText("Analyzing video…");autoResult.setText("Finding wheel, button and falling ball…");autoPreview.setVisibility(View.GONE);
        autoVideo=new FrameSource.Video(this,uri,new FrameSource.Listener(){
            int n;boolean portrait=true;
            public void frame(Bitmap bitmap,double seconds,long received,long exposure){
                try{
                    if(bitmap.getWidth()>=bitmap.getHeight()){portrait=false;return;}
                    Bitmap scaled=Bitmap.createScaledBitmap(bitmap,AutoAnalyzer.W,AutoAnalyzer.H,true);
                    int[] pixels=new int[AutoAnalyzer.W*AutoAnalyzer.H];scaled.getPixels(pixels,0,AutoAnalyzer.W,0,0,AutoAnalyzer.W,AutoAnalyzer.H);
                    if(scaled!=bitmap)scaled.recycle();
                    analyzer.add(pixels,seconds);n++;
                    if(n%15==0)ui.post(()->{if(id==autoGeneration)autoStatus.setText("Analyzing "+fmt(seconds,1)+" s • "+n+" frames");});
                }finally{bitmap.recycle();}
            }
            public void message(String message){
                if(!message.startsWith("End of recording")){
                    ui.post(()->{if(id==autoGeneration){autoStatus.setText("Analysis failed");autoResult.setText(message);}});return;
                }
                if(!portrait&&n==0){ui.post(()->{if(id==autoGeneration){autoStatus.setText("Unsupported camera orientation");autoResult.setText("Use a portrait recording with the full machine visible.");}});return;}
                AutoAnalyzer.Result result=analyzer.finish();
                Bitmap evidence=null;
                if(Double.isFinite(result.nearWheel)){
                    android.media.MediaMetadataRetriever retriever=new android.media.MediaMetadataRetriever();
                    try{retriever.setDataSource(MainActivity.this,uri);evidence=retriever.getFrameAtTime((long)(result.nearWheel*1e6),android.media.MediaMetadataRetriever.OPTION_CLOSEST);}
                    catch(Exception ignored){}finally{try{retriever.release();}catch(Exception ignored){}}
                }
                final Bitmap preview=evidence;
                String digest=null;
                if(learn)try{digest=videoDigest(uri);}catch(Exception ignored){}
                final String hash=digest;
                ui.post(()->{
                    if(id!=autoGeneration){if(preview!=null)preview.recycle();return;}
                    showAutoResult(result,"Video");
                    if(learn){if(hash==null)timingStatus.setText("Could not read video fingerprint.");else confirmReference(analyzer,result,hash);}
                    if(preview!=null){autoPreview.setImageBitmap(preview);autoPreview.setVisibility(View.VISIBLE);}
                });
            }
        });autoVideo.startFast();
    }
    private void showAutoResult(AutoAnalyzer.Result result,String sourceName){
        lastAuto=result;autoStatus.setText("Analysis complete • estimates only");
        autoResult.setText(result.summary());
        String history=getPreferences(MODE_PRIVATE).getString("auto_reports","");
        String date=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.US).format(new java.util.Date());
        String record=date+" • "+sourceName+"\n"+result.summary();
        String combined=record+(history.isEmpty()?"":"\n\n──────────\n\n"+history);
        if(combined.length()>16000)combined=combined.substring(0,16000);
        getPreferences(MODE_PRIVATE).edit().putString("auto_reports",combined).apply();
    }
    private void showAutoHistory(){
        String h=getPreferences(MODE_PRIVATE).getString("auto_reports","");
        new android.app.AlertDialog.Builder(this).setTitle("Saved analysis reports")
            .setMessage(h.isEmpty()?"No completed reports yet.":h)
            .setNegativeButton("Close",null)
            .setNeutralButton("Clear",(dialog,which)->new android.app.AlertDialog.Builder(this)
                .setTitle("Clear saved reports?").setNegativeButton("Cancel",null)
                .setPositiveButton("Clear",(dd,ww)->getPreferences(MODE_PRIVATE).edit().remove("auto_reports").apply()).show()).show();
    }
    private void requestAutoCamera(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.CAMERA},AUTO_CAMERA);return;
        }
        startAutoCamera();
    }
    private void startAutoCamera(){
        cancelAuto();stopSource();lastAuto=null;
        final int id=autoGeneration;final AutoAnalyzer analyzer=new AutoAnalyzer();
        autoStatus.setText("Live scan • hold the entire machine in view for 15 seconds");
        autoResult.setText("Measuring visible motion. No automatic release cue in this mode.");
        autoPreview.setVisibility(View.VISIBLE);
        autoCamera=new FrameSource.Camera(this,new FrameSource.Listener(){
            double start=Double.NaN;int n;boolean done;
            public void frame(Bitmap bitmap,double seconds,long received,long exposure){
                if(done){bitmap.recycle();return;}
                if(!Double.isFinite(start))start=seconds;
                double elapsed=seconds-start;
                try{
                    if(bitmap.getWidth()>=bitmap.getHeight())return;
                    Bitmap scaled=Bitmap.createScaledBitmap(bitmap,AutoAnalyzer.W,AutoAnalyzer.H,true);
                    int[] pixels=new int[AutoAnalyzer.W*AutoAnalyzer.H];scaled.getPixels(pixels,0,AutoAnalyzer.W,0,0,AutoAnalyzer.W,AutoAnalyzer.H);
                    if(scaled!=bitmap)scaled.recycle();
                    analyzer.add(pixels,elapsed);n++;
                    if(n%10==1){
                        Bitmap thumb=Bitmap.createScaledBitmap(bitmap,180,320,true);
                        if(thumb==bitmap)thumb=bitmap.copy(Bitmap.Config.ARGB_8888,false);
                        final Bitmap preview=thumb;
                        ui.post(()->{if(id==autoGeneration){autoPreview.setImageBitmap(preview);autoStatus.setText("Live scan • "+fmt(Math.min(elapsed,15),1)+" / 15 s");}else preview.recycle();});
                    }
                    if(elapsed>=15){
                        done=true;AutoAnalyzer.Result result=analyzer.finish();
                        ui.post(()->{if(id==autoGeneration){if(autoCamera!=null){autoCamera.close();autoCamera=null;}showAutoResult(result,"Live scan");}});
                    }
                }finally{bitmap.recycle();}
            }
            public void message(String message){
                ui.post(()->{if(id==autoGeneration){cancelAuto();autoStatus.setText("Camera unavailable");autoResult.setText(message);}});
            }
        });autoCamera.start();
    }
    private java.io.File timingFile(){return new java.io.File(getFilesDir(),"timing-reference-v4.bin");}
    private void loadTimingProfile(){
        try{if(timingFile().exists())timingProfile=LiveTiming.Profile.load(timingFile());}catch(Exception e){timingProfile=null;}
        reactionMeasured=getPreferences(MODE_PRIVATE).getBoolean("reaction_measured",false);
        reactionSeconds=getPreferences(MODE_PRIVATE).getFloat("reaction_seconds",.20f);
        refreshTimingStatus();
    }
    private void refreshTimingStatus(){
        timingStatus.setText(timingProfile==null?"Learn a successful video first.":timingProfile.trials()+" confirmed recording(s) • observed delay "+fmt(timingProfile.delay()*1000,0)+" ms • "+(reactionMeasured?"reaction "+fmt(reactionSeconds*1000,0)+" ms":"reaction test not done")+(timingProfile.trials()<3?" • countdown only":" • practice cue requires stable tracking and reaction test"));
    }
    private void chooseLearn(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("video/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,LEARN_OPEN);
    }
    private String videoDigest(Uri uri)throws Exception{
        java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
        try(java.io.InputStream in=getContentResolver().openInputStream(uri)){
            if(in==null)throw new java.io.IOException("Video unavailable");byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))!=-1){if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();digest.update(buf,0,n);}
        }
        StringBuilder s=new StringBuilder();for(byte v:digest.digest())s.append(String.format(Locale.US,"%02x",v&255));return s.toString();
    }
    private void confirmReference(AutoAnalyzer analyzer,AutoAnalyzer.Result result,String hash){
        new android.app.AlertDialog.Builder(this).setTitle("Was this a successful jackpot round?")
            .setMessage("Only confirm if you personally observed the jackpot. The app cannot read the prize label reliably.")
            .setNegativeButton("No / unsure",null).setPositiveButton("Yes, jackpot",(dialog,which)->{
                try{
                    LiveTiming.Profile candidate=timingProfile==null?LiveTiming.learn(analyzer,result,hash):LiveTiming.Profile.load(timingFile());
                    if(timingProfile!=null)LiveTiming.validate(candidate,analyzer,result,hash);
                    candidate.save(timingFile());timingProfile=candidate;refreshTimingStatus();
                }catch(Exception e){timingStatus.setText("Reference not saved: "+e.getMessage());}
            }).show();
    }
    private void resetTimingProfile(){
        new android.app.AlertDialog.Builder(this).setTitle("Reset learned wheel?")
            .setNegativeButton("Cancel",null).setPositiveButton("Reset",(d,w)->{cancelAuto();timingFile().delete();timingProfile=null;refreshTimingStatus();}).show();
    }
    private void reactionTest(){
        cancelAuto();reactionSamples.clear();reactionRound();
    }
    private void reactionRound(){
        if(reactionSamples.size()>=5){
            Collections.sort(reactionSamples);reactionSeconds=reactionSamples.get(2);reactionMeasured=true;
            getPreferences(MODE_PRIVATE).edit().putBoolean("reaction_measured",true).putFloat("reaction_seconds",(float)reactionSeconds).apply();refreshTimingStatus();return;
        }
        Button tap=button("Wait for GO",()->{},false);
        final long[] ready={0};final android.app.AlertDialog d=new android.app.AlertDialog.Builder(this).setTitle("Reaction test "+(reactionSamples.size()+1)+"/5").setView(tap).setNegativeButton("Cancel",null).create();
        tap.setOnClickListener(v->{
            if(ready[0]==0){tap.setText("Too early — wait for GO");return;}
            double elapsed=(SystemClock.elapsedRealtimeNanos()-ready[0])/1e9;
            d.dismiss();if(elapsed>=.10&&elapsed<=1.5)reactionSamples.add(elapsed);reactionRound();
        });
        d.show();ui.postDelayed(()->{if(d.isShowing()){ready[0]=SystemClock.elapsedRealtimeNanos();tap.setText("GO — TAP");tap.setBackground(shape(MINT,10));tap.setTextColor(BG);}},1000+new Random().nextInt(1800));
    }
    private void requestTimingCamera(){
        if(timingProfile==null){timingStatus.setText("Learn a successful jackpot video first.");return;}
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},TIMING_CAMERA);return;}
        startTimingCamera();
    }
    private void startTimingCamera(){
        if(timingProfile==null)return;
        cancelAuto();stopSource();final int id=autoGeneration;
        final LiveTiming.Profile profile=timingProfile;
        final LiveTiming.Tracker tracker=new LiveTiming.Tracker(profile);
        final double reaction=reactionSeconds;final boolean measured=reactionMeasured;
        timingStatus.setText("Point at the same machine, same angle. Tracking…");timingCountdown.setText("WAIT");
        timingPreview.setVisibility(View.VISIBLE);
        timingRunning=true;lastTimingUi=SystemClock.elapsedRealtimeNanos();ui.postDelayed(timingWatchdog,150);
        autoCamera=new FrameSource.Camera(this,new FrameSource.Listener(){
            double previous=Double.NaN;long lastCue=0;
            public void frame(Bitmap bitmap,double seconds,long received,long exposure){
                try{
                    if(bitmap.getWidth()>=bitmap.getHeight())return;
                    Bitmap scaled=Bitmap.createScaledBitmap(bitmap,AutoAnalyzer.W,AutoAnalyzer.H,true);
                    int[] pixels=new int[AutoAnalyzer.W*AutoAnalyzer.H];scaled.getPixels(pixels,0,AutoAnalyzer.W,0,0,AutoAnalyzer.W,AutoAnalyzer.H);
                    if(scaled!=bitmap)scaled.recycle();
                    long now=SystemClock.elapsedRealtimeNanos();
                    double age=exposure>0&&now>=exposure?(now-exposure)/1e9:Double.NaN;
                    LiveTiming.Reading reading=tracker.update(pixels,seconds,age,reaction,measured);
                    Motion.Prediction p=reading.prediction;
                    double wait=p==null?Double.NaN:p.untilPress;
                    boolean crossing=reading.cueEligible&&Double.isFinite(previous)&&previous>.08&&wait<=.08&&now-lastCue>1_000_000_000L;
                    if(!timingUiPending.compareAndSet(false,true))return;
                    previous=wait;if(crossing)lastCue=now;
                    Bitmap thumb=Bitmap.createScaledBitmap(bitmap,180,320,true);
                    if(thumb==bitmap)thumb=bitmap.copy(Bitmap.Config.ARGB_8888,false);
                    final Bitmap preview=thumb;
                    ui.post(()->{
                        try{
                            if(id!=autoGeneration){preview.recycle();return;}
                            timingPreview.setImageBitmap(preview);lastTimingUi=SystemClock.elapsedRealtimeNanos();
                            if(p==null){timingCountdown.setText("WAIT");timingCountdown.setTextColor(GOLD);timingStatus.setText(Double.isFinite(age)?"Tracking uncertain — keep the wheel visible and hold steady.":"Camera timing unavailable — no cue.");return;}
                            double elapsed=(SystemClock.elapsedRealtimeNanos()-now)/1e9;
                            double remaining=wait-elapsed;
                            if(elapsed>.10){timingCountdown.setText("WAIT");timingStatus.setText("Camera processing delayed.");return;}
                            boolean near=remaining<=.08&&remaining>=-.05;
                            timingCountdown.setText(near?(reading.cueEligible?"TEST NOW":"ALIGNMENT (preview)"):fmt(Math.max(0,remaining),2)+" s");
                            timingCountdown.setTextColor(near?MINT:INK);
                            timingStatus.setText(fmt(reading.fit.rpm,2)+" RPM • estimated uncertainty ±"+fmt(p.uncertainty*1000,0)+" ms • "+(reading.cueEligible?"practice cue eligible":"preview only"));
                            if(crossing&&remaining>=-.05&&timingSound.isChecked()){
                                try{if(tone==null)tone=new ToneGenerator(AudioManager.STREAM_MUSIC,80);tone.startTone(ToneGenerator.TONE_PROP_BEEP,60);}catch(Exception ignored){}
                                try{Vibrator v=(Vibrator)getSystemService(VIBRATOR_SERVICE);if(v!=null&&v.hasVibrator())v.vibrate(VibrationEffect.createOneShot(45,VibrationEffect.DEFAULT_AMPLITUDE));}catch(Exception ignored){}
                            }
                        }finally{timingUiPending.set(false);}
                    });
                }finally{bitmap.recycle();}
            }
            public void message(String message){ui.post(()->{if(id==autoGeneration){cancelAuto();timingStatus.setText(message);}});}
        });autoCamera.start();
    }
    private void chooseVideo(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("video/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,OPEN);}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(request==LEARN_OPEN){startAuto(data.getData(),true);return;}
        if(request==AUTO_OPEN){startAuto(data.getData());return;}
        if(request==OPEN){cancelAuto();videoUri=data.getData();startVideo(false);}
        if(request==SAVE){
            try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"w")){
                if(out==null)throw new IllegalStateException("No writable file");
                out.write(csv.toString().getBytes(StandardCharsets.UTF_8));setStatus("CSV exported.");
            }catch(Exception e){setStatus("Export failed: "+e.getMessage());}
        }
    }
    private void exportCsv(){Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("text/csv");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_TITLE,"ball-game-analysis.csv");startActivityForResult(i,SAVE);}
    private void stopSource(){
        generation++;demo=false;demoPlay=false;live=false;frozen=false;ui.removeCallbacks(demoTicker);
        if(video!=null){video.close();video=null;}if(camera!=null){camera.close();camera=null;}
        previousWait=Double.NaN;estimator.clear();estimate=null;
    }
    private void resetSource(boolean keep){
        cueAngle=Double.NaN;
        stopSource();clearBall();sessionNo++;press=release=Double.NaN;awaitingOutcome=false;markerAngle=Double.NaN;timestamp=0;
        if(!keep){wheel=null;tracker=null;stabilizer=null;targetRadius=dropRadius=1;markerOffset=0;sourceWidth=0;sourceHeight=0;taps.clear();calStage=-1;}else if(stabilizer!=null)stabilizer.reset();
        stableFrame=true;
        if(image!=null){image.recycle();image=null;}viewport.invalidate();
        updateMetrics(null,null,0);guide.setText(keep&&tracker!=null?"Calibration retained":"Calibrate wheel geometry");
    }
    private FrameSource.Listener listener(int id, boolean isLive){
        return new FrameSource.Listener(){
            public void frame(Bitmap bitmap,double seconds,long received,long exposure){
                if(isLive&&!cameraPending.compareAndSet(false,true)){bitmap.recycle();return;}
                CountDownLatch finished=new CountDownLatch(1);
                ui.post(()->{
                    try{if(id==generation)onFrame(bitmap,seconds,received,exposure);else bitmap.recycle();}
                    finally{if(isLive)cameraPending.set(false);finished.countDown();}
                });
                if(!isLive)try{finished.await(2,TimeUnit.SECONDS);}catch(InterruptedException ignored){Thread.currentThread().interrupt();}
            }
            public void message(String s){ui.post(()->{if(id==generation){setStatus(s);playButton.setText("Play / track");}});}
        };
    }
    private void startVideo(boolean keep){
        if(videoUri==null)return;
        resetSource(keep);source.setText("RECORDING  •  ON-DEVICE");playButton.setText("Play / track");
        setStatus("Opening video. First decoded frame will pause for calibration.");
        video=new FrameSource.Video(this,videoUri,listener(generation,false));video.start();
    }
    private void requestCamera(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA);return;}startCamera();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==TIMING_CAMERA){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)startTimingCamera();else timingStatus.setText("Camera permission denied.");return;}
        if(request==AUTO_CAMERA){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)startAutoCamera();else autoStatus.setText("Camera permission denied. Video analysis remains available.");return;}
        if(request==CAMERA&&results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)startCamera();
        else if(request==CAMERA)setStatus("Camera permission denied. Video import remains available.");
    }
    private void startCamera(){
        cancelAuto();resetSource(false);live=true;source.setText("REAR CAMERA  •  LIVE");playButton.setText("Freeze");
        setStatus("Hold phone steady. Tap Calibrate to freeze and select wheel points.");
        camera=new FrameSource.Camera(this,listener(generation,true));camera.start();
    }
    private void startDemo(){
        cancelAuto();resetSource(false);demo=true;demoPlay=true;demoStart=SystemClock.elapsedRealtimeNanos();
        source.setText("SIMULATED DEMO  •  NOT MACHINE DATA");setStatus("Synthetic wheel: 36 RPM, simulated marker. Enter timing values to explore.");
        playButton.setText("Freeze");ui.post(demoTicker);
    }
    private Bitmap demoFrame(double t){
        Bitmap b=Bitmap.createBitmap(540,540,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.drawColor(0xff14202c);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(0xff293c4c);c.drawCircle(270,270,235,p);p.setColor(0xff3a5366);c.drawCircle(270,270,215,p);
        double a=t*Motion.TAU*.6;
        for(int i=0;i<12;i++){double x=a+i*Motion.TAU/12;float px=(float)(270+190*Math.cos(x)),py=(float)(270+190*Math.sin(x));p.setColor(i==0?GOLD:0xff0e1720);c.drawCircle(px,py,21,p);p.setColor(i==0?0xff593900:MUTED);p.setTextSize(14);p.setTextAlign(Paint.Align.CENTER);c.drawText(i==0?"JP":Integer.toString(i*10),px,py+5,p);}
        p.setColor(INK);p.setTextSize(18);c.drawText("SYNTHETIC TEST",270,270,p);return b;
    }
    private void configureDemo(Bitmap bm,double t){
        wheel=new Motion.Wheel(.5,.5,190/540.0,0,0,190/540.0);dropAngle=3*Math.PI/2;
        tracker=new Motion.Tracker(wheel,pixels(bm),Motion.wrap(t*Motion.TAU*.6));
        guide.setText("Demo geometry is pre-calibrated");
    }
    private void togglePlay(){
        if(calStage>=0||ballStage>=0){setStatus("Finish calibration or cancel it first.");return;}
        if(video!=null){if(video.playing()){video.pause();playButton.setText("Play / track");}else{video.play();playButton.setText("Pause");}}
        else if(live||demo){frozen=!frozen;estimator.clear();estimate=null;previousWait=Double.NaN;playButton.setText(frozen?"Resume tracking":"Freeze");}
        else setStatus("Choose a video, camera, or demo first.");
    }
    private void stepFrame(){if(video==null){setStatus("Frame stepping is for recorded video.");return;}if(calStage>=0||ballStage>=0){setStatus("Complete calibration first.");return;}video.step();playButton.setText("Play / track");}
    private void rewind(){if(video!=null)startVideo(true);else if(demo)startDemo();else setStatus("Rewind is available for recordings.");}
    private void startCalibration(){
        cueAngle=Double.NaN;
        if(image==null){setStatus("Load a frame first.");return;}
        ballStage=-1;
        if(video!=null)video.pause();frozen=true;playButton.setText("Play / track");
        taps.clear();calStage=0;wheel=null;tracker=null;stabilizer=null;stableFrame=true;targetRadius=dropRadius=1;markerOffset=0;estimator.clear();estimate=null;markerAngle=Double.NaN;previousWait=Double.NaN;instruction();viewport.invalidate();
    }
    private void resetCalibration(){
        cueAngle=Double.NaN;
        taps.clear();calStage=-1;ballStage=-1;wheel=null;tracker=null;stabilizer=null;stableFrame=true;estimator.clear();estimate=null;markerAngle=Double.NaN;previousWait=Double.NaN;
        frozen=false;guide.setText("Calibration cleared");updateMetrics(null,null,0);viewport.invalidate();
    }
    private void instruction(){
        String[] names={"1/9  Tap RIGHT cardinal point on outer hole-center ring","2/9  Tap NEAR cardinal point on same ring","3/9  Tap LEFT cardinal point on same ring","4/9  Tap FAR cardinal point on same ring","5/9  Tap fixed ball contact point","6/9  Tap center of target prize hole","7/9  Tap distinctive moving detail (red jackpot rim)","8/9  Tap stationary cabinet detail A","9/9  Tap distant stationary cabinet detail B"};
        guide.setText(names[calStage]);setStatus("Select accurately on the frozen image. Keep camera fixed after calibration.");
    }
    private void tap(float x,float y){
        if(ballStage>=0){
            if(ballStage==0){ballX=x;ballY=y;ballStage=1;guide.setText("Ball 2/2  Tap the visible outer edge of the ball");viewport.invalidate();return;}
            double radius=Math.hypot((x-ballX)*image.getWidth(),(y-ballY)*image.getHeight());
            try{
                ballTracker=new Motion.BallTracker(pixels(image),ballX,ballY,radius/image.getWidth(),radius/image.getHeight());
                ballStage=-1;guide.setText("Ball appearance calibrated");setStatus("Resume tracking. Ball may be lost after occlusion; recalibrate if needed.");ballText.setText("Ball template ready");
            }catch(Exception e){setStatus(e.getMessage());}
            viewport.invalidate();return;
        }
        if(calStage<0)return;
        taps.add(new float[]{x,y});calStage++;
        try{
            if(calStage==4)wheel=Motion.Wheel.projective(taps.get(0),taps.get(1),taps.get(2),taps.get(3));
            if(calStage==5){dropAngle=wheel.angle(x,y);dropRadius=wheel.radius(x,y);if(!Double.isFinite(dropRadius)||dropRadius<.12||dropRadius>1.25)throw new IllegalArgumentException("Select contact on the prize ring.");}
            if(calStage==6){markerAngle=wheel.angle(x,y);targetRadius=wheel.radius(x,y);if(!Double.isFinite(targetRadius)||Math.abs(targetRadius-dropRadius)>.16)throw new IllegalArgumentException("Target and drop must be on the same physical ring.");}
            if(calStage==7){
                double angle=wheel.angle(x,y),radius=wheel.radius(x,y);
                markerOffset=Motion.signed(markerAngle-angle);
                tracker=new Motion.Tracker(wheel,pixels(image),angle,radius);
                sourceWidth=image.getWidth();sourceHeight=image.getHeight();
            }
            if(calStage==9){stabilizer=new Motion.Stabilizer(pixels(image),taps.get(7),taps.get(8));finishCalibration();return;}
            instruction();
        }catch(Exception e){
            if(calStage==4){taps.clear();calStage=0;wheel=null;}
            else if(calStage==9){while(taps.size()>7)taps.remove(taps.size()-1);calStage=7;}
            else{taps.remove(taps.size()-1);calStage--;}
            instruction();setStatus(e.getMessage());
        }
        viewport.invalidate();
    }
    private void finishCalibration(){
        calStage=-1;guide.setText(stabilizer==null?"Calibrated • fixed camera only":"Calibrated • two cabinet anchors");
        setStatus("Resume playback. Tracking quality and uncertainty are estimates, not win probability.");
        playButton.setText("Resume tracking");viewport.invalidate();
    }
    private void skipAnchors(){
        if(calStage!=7&&calStage!=8){setStatus("Complete the seven wheel calibration points first.");return;}
        stabilizer=null;finishCalibration();
    }
    private void referenceTrial(){
        new android.app.AlertDialog.Builder(this).setTitle("Observed reference recording")
            .setMessage("30 FPS, 255 frames, 8.50 s. Finger contact: frame 198 (6.60 s). Clearly descending ball: frame 213 (7.10 s). Ball above jackpot: frame 225 (7.50 s). Jackpot region illuminates: frame 226 (7.53 s). Approximate visual interval: 933 ms; actual switch time unknown. One round does not establish repeatability. Reference values are not imported as validated calibration.")
            .setPositiveButton("OK",null).show();
    }
    private void calibrateBall(){
        if(image==null||calStage>=0){setStatus("Load a frame and finish wheel calibration first.");return;}
        if(video!=null)video.pause();frozen=true;clearBall();ballStage=0;
        guide.setText("Ball 1/2  Tap center of visible falling ball");playButton.setText("Resume tracking");viewport.invalidate();
    }
    private void clearBall(){
        ballStage=-1;ballTracker=null;ballMatch=null;lastBallTime=Double.NaN;ballTrail.clear();
        if(ballText!=null)ballText.setText("Optional ball tracking not calibrated.");
        if(viewport!=null)viewport.invalidate();
    }
    private void updateBall(Motion.Pixels pixels,double t,Bitmap b){
        if(ballTracker==null)return;
        ballMatch=ballTracker.detect(pixels);
        if(ballMatch.quality<.35){lastBallTime=Double.NaN;ballTrail.clear();ballText.setText("Ball lost / ambiguous — recalibrate when visible.");return;}
        double speed=Double.NaN;
        if(t>lastBallTime)speed=Math.hypot((ballMatch.x-lastBallX)*b.getWidth(),(ballMatch.y-lastBallY)*b.getHeight())/(t-lastBallTime);
        lastBallX=ballMatch.x;lastBallY=ballMatch.y;lastBallTime=t;
        ballTrail.add(new float[]{(float)ballMatch.x,(float)ballMatch.y});
        while(ballTrail.size()>24)ballTrail.removeFirst();
        ballText.setText("Ball: "+(Double.isFinite(speed)?fmt(speed,0)+" px/s":"measuring")+"  •  match "+fmt(ballMatch.quality*100,0)+"%  •  scaled image");
    }
    private Motion.Pixels pixels(Bitmap b){
        final int w=b.getWidth(),h=b.getHeight();final int[] arr=new int[w*h];b.getPixels(arr,0,w,0,0,w,h);
        return (x,y)->x<0||y<0||x>=1||y>=1?-1:arr[Math.min(h-1,(int)(y*h))*w+Math.min(w-1,(int)(x*w))]&0xffffff;
    }
    private void onFrame(Bitmap b,double t,long received,long exposure){
        cueAngle=Double.NaN;
        if(((live||demo)&&frozen)||calStage>=0||ballStage>=0){b.recycle();return;}
        if(image!=null)image.recycle();image=b;timestamp=t;
        frameText.setText(String.format(Locale.US,"%s  •  %d × %d",live?"Camera timestamp "+fmt(t,3):"Frame time "+fmt(t,3)+" s",b.getWidth(),b.getHeight()));
        double age=0; boolean knownLatency=true;
        if(live){
            long now=SystemClock.elapsedRealtimeNanos();
            knownLatency=exposure>0&&now>=exposure;
            age=(now-(knownLatency?exposure:received))/1e9;
        }
        Motion.Match m=null;Motion.Prediction prediction=null;
        Motion.Pixels framePixels=(tracker!=null||ballTracker!=null)?pixels(b):null;
        updateBall(framePixels,t,b);
        if(tracker!=null&&calStage<0){
            if(sourceWidth!=0&&(sourceWidth!=b.getWidth()||sourceHeight!=b.getHeight())){
                resetCalibration();setStatus("Frame dimensions changed: calibrate again.");
            }else{
                stableFrame=stabilizer==null||stabilizer.update(framePixels);
                if(!stableFrame){
                    estimator.clear();estimate=null;markerAngle=Double.NaN;previousWait=Double.NaN;
                    updateMetrics(null,null,age);setStatus("Cabinet anchor lost; hold still or recalibrate.");viewport.invalidate();return;
                }
                Motion.Match raw=tracker.detect(stabilizer==null?framePixels:stabilizer.corrected(framePixels));
                m=new Motion.Match(Motion.wrap(raw.angle+markerOffset),raw.quality,raw.error);
                markerAngle=m.quality>=.25?m.angle:Double.NaN;
                if(live&&knownLatency)age=(SystemClock.elapsedRealtimeNanos()-exposure)/1e9;
                estimate=estimator.add(t,m.angle,m.quality);
                double delay=number(delayInput)/1000,sd=Math.max(.001,number(deviationInput)/1000),reaction=number(reactionInput)/1000,extra=number(extraInput)/1000,half=Math.toRadians(number(widthInput));
                if(!Double.isFinite(delay)||!Double.isFinite(sd)||!Double.isFinite(reaction)||!Double.isFinite(extra)||!Double.isFinite(half)||delay<=0||half>Math.PI/2)prediction=null;
                else if(!live||knownLatency){
                    prediction=Motion.predict(estimate,dropAngle,delay,sd,age+(live?extra:0),reaction,half);
                    if(prediction!=null){
                        cueAngle=Motion.wrap(dropAngle-estimate.omega*(delay+reaction+age+(live?extra:0)));
                        cueAngleUsable=prediction.usable;
                    }
                }
                if(live&&!knownLatency)setStatus("Camera exposure clock is not comparable to system clock; timing cue disabled on this device.");
                updateMetrics(m,prediction,age);
                if(csvRows<50000){csvRows++;append("sample",m,prediction,"");}
                maybeCue(prediction);
            }
        }else updateMetrics(null,null,age);
        viewport.invalidate();
    }
    private void updateMetrics(Motion.Match m,Motion.Prediction p,double age){
        rpmText.setText(estimate==null?"—":fmt(estimate.rpm,1)+" RPM");
        phaseText.setText(m==null||m.quality<.25?"—":fmt(Math.toDegrees(m.angle),1)+"°");
        qualityText.setText(m==null?"—":fmt(m.quality*100,0)+"%");
        qualityText.setTextColor(m!=null&&m.quality>=.55?MINT:GOLD);
        if(estimate!=null){
            double angleError=Math.toDegrees(estimate.residual);
            detail.setText(fmt(estimate.omega,2)+" rad/s  •  "+estimate.samples+" samples  •  fit residual "+fmt(angleError,2)+"°"+(live?"  •  frame age "+fmt(age*1000,0)+" ms":""));
        }else detail.setText(m!=null&&m.quality<.25?"Marker lost or ambiguous; reposition / recalibrate.":"Waiting for consistent motion samples.");
        if(p==null){waitText.setText("—");windowText.setText("Need stable tracking, measured delay, and valid timing settings.");}
        else{
            waitText.setText((p.usable?"":"≈ ")+fmt(p.untilPress*1000,0)+" ms");
            windowText.setText((live?"Estimated cue in ":"Estimated cue offset from frame: ")+fmt(p.untilPress,3)+" s\nPeriod "+fmt(p.period,3)+" s  •  hole ±"+fmt(p.halfWindow*1000,0)+" ms  •  model uncertainty ±"+fmt(p.uncertainty*1000,0)+" ms"+(p.usable?"":"\nUncertainty too high or projection too far; cue withheld."));
        }
    }
    private void maybeCue(Motion.Prediction p){
        if(!live||!cuesArmed||!stableFrame||p==null||!p.usable||delays.count()<3||number(deviationInput)/1000+1e-6<Math.max(.001,delays.std())||Math.abs(number(delayInput)/1000-delays.mean())>.002){previousWait=Double.NaN;return;}
        long now=SystemClock.elapsedRealtimeNanos();
        // Frame-discrete cue at entry of the estimated timing window. No automatic machine input.
        double threshold=Math.min(.05,p.halfWindow);
        if(p.untilPress<=threshold&&Double.isFinite(previousWait)&&previousWait>threshold&&now-lastCueNanos>500_000_000L){
            try{if(tone==null)tone=new ToneGenerator(AudioManager.STREAM_MUSIC,80);tone.startTone(ToneGenerator.TONE_PROP_BEEP,60);}catch(Exception ignored){}
            try{Vibrator vib=(Vibrator)getSystemService(VIBRATOR_SERVICE);if(vib!=null&&vib.hasVibrator())vib.vibrate(VibrationEffect.createOneShot(45,VibrationEffect.DEFAULT_AMPLITUDE));}catch(Exception ignored){}
            lastCueNanos=now;
        }
        previousWait=p.untilPress;
    }
    private boolean pausedRecording(){return video!=null&&!video.playing()&&image!=null&&calStage<0;}
    private void mark(String type){
        if(!pausedRecording()){setStatus("Pause a real video at the event frame to mark a trial.");return;}
        if("press".equals(type)){press=timestamp;release=Double.NaN;awaitingOutcome=false;append("press",null,null,"");setStatus("Press marked at "+fmt(timestamp,3)+" s");}
        else if("release".equals(type)){
            if(!Double.isFinite(press)||timestamp<press){setStatus("Mark press first.");return;}
            release=timestamp;append("release",null,null,"");setStatus("Release delay "+fmt((release-press)*1000,1)+" ms");
        }else{
            if(!Double.isFinite(press)||timestamp<=press||Double.isFinite(release)&&timestamp<release){setStatus("Mark press and advance to wheel contact.");return;}
            double measured=timestamp-press;
            if(!delays.add(measured)){setStatus("Invalid press-to-contact interval (must be 0–10 s).");return;}
            append("contact",null,null,"press_to_contact="+fmt(measured,6)+(Double.isFinite(release)?";press_to_release="+fmt(release-press,6):""));
            getPreferences(MODE_PRIVATE).edit().putString("delays",getPreferences(MODE_PRIVATE).getString("delays","")+measured+",").apply();
            press=release=Double.NaN;awaitingOutcome=true;applyDelays();
            setStatus("Measured interval "+fmt(measured*1000,1)+" ms. Mark the observed outcome.");
        }
    }
    private void restoreDelays(){
        String saved=getPreferences(MODE_PRIVATE).getString("delays","");
        for(String s:saved.split(",")){try{delays.add(Double.parseDouble(s));}catch(Exception ignored){}}
        applyDelays();
    }
    private void applyDelays(){
        if(delays.count()>0){delayInput.setText(fmt(delays.mean()*1000,2));if(delays.count()>1)deviationInput.setText(fmt(Math.max(1,delays.std()*1000),2));}
        history.setText(delays.count()==0?"No measured trials yet.":delays.count()+" measured interval(s)  •  mean "+fmt(delays.mean()*1000,1)+" ms"+(delays.count()>1?"  •  SD "+fmt(delays.std()*1000,1)+" ms":"  •  measure more trials"));
    }
    private void outcome(boolean jackpot){
        if(!awaitingOutcome||!pausedRecording()){setStatus("Mark a contact and pause at the outcome first.");return;}
        awaitingOutcome=false;append("outcome",null,null,jackpot?"jackpot":"other");setStatus("Observed outcome recorded.");
    }
    private void clearTrials(){new android.app.AlertDialog.Builder(this).setTitle("Clear calibration trials?").setMessage("This clears saved timing intervals and the current CSV log.").setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{
        getPreferences(MODE_PRIVATE).edit().remove("delays").apply();recreate();
    }).show();}
    private void append(String kind,Motion.Match m,Motion.Prediction p,String note){
        csv.append(sessionNo).append(',').append(demo?"demo":live?"camera":"recording").append(',').append(kind).append(',').append(fmt(timestamp,6)).append(',').append(m==null?"":fmt(Math.toDegrees(m.angle),4)).append(',').append(estimate==null?"":fmt(estimate.rpm,4)).append(',').append(m==null?"":fmt(m.quality,4)).append(',').append(estimate==null?"":fmt(Math.toDegrees(estimate.residual),4)).append(',').append(Double.isFinite(number(delayInput))?fmt(number(delayInput)/1000,6):"").append(',').append(p==null?"":fmt(p.untilPress,6)).append(',').append(p==null?"":fmt(p.uncertainty,6)).append(',').append(ballMatch==null||ballMatch.quality<.35?"":fmt(ballMatch.x,6)).append(',').append(ballMatch==null||ballMatch.quality<.35?"":fmt(ballMatch.y,6)).append(',').append(ballMatch==null?"":fmt(ballMatch.quality,4)).append(',').append(note).append('\n');
    }
    private static double number(EditText e){try{double n=Double.parseDouble(e.getText().toString());return Double.isFinite(n)&&n>=0?n:Double.NaN;}catch(Exception ex){return Double.NaN;}}
    private static String fmt(double value,int digits){return String.format(Locale.US,"%."+digits+"f",value);}
    @Override protected void onPause(){super.onPause();if(autoCamera!=null)cancelAuto();if(video!=null){video.pause();playButton.setText("Play / track");}if(live){stopSource();source.setText("CAMERA STOPPED");setStatus("Open camera again to resume.");}if(demo)frozen=true;}
    @Override protected void onDestroy(){cancelAuto();stopSource();if(image!=null)image.recycle();if(tone!=null)tone.release();super.onDestroy();}
    private final class WheelView extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final RectF bounds=new RectF();
        WheelView(){super(MainActivity.this);setBackground(shape(BG,12));setContentDescription("Video frame. Tap calibration points on the wheel image.");}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);if(image==null){paint.setColor(MUTED);paint.setTextSize(dp(15));paint.setTextAlign(Paint.Align.CENTER);c.drawText("Video / camera preview",getWidth()/2f,getHeight()/2f,paint);return;}
            float s=Math.min((float)getWidth()/image.getWidth(),(float)getHeight()/image.getHeight()),w=image.getWidth()*s,h=image.getHeight()*s;
            bounds.set((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);
            c.drawBitmap(image,null,bounds,paint);
            if(wheel!=null&&stableFrame){
                Path path=new Path();for(int i=0;i<=180;i++){double a=Motion.TAU*i/180;float x=WX(wheel.x(a,targetRadius),wheel.y(a,targetRadius)),y=WY(wheel.x(a,targetRadius),wheel.y(a,targetRadius));if(i==0)path.moveTo(x,y);else path.lineTo(x,y);}path.close();
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));paint.setColor(MINT);c.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);
                if(calStage<0||calStage>=5)wheelDot(c,dropAngle,dropRadius,GOLD,"DROP");
                if(Double.isFinite(markerAngle))wheelDot(c,markerAngle,targetRadius,MINT,"JP");
                if(Double.isFinite(cueAngle))wheelDot(c,cueAngle,targetRadius,cueAngleUsable?0xffc6a4ff:MUTED,"CUE");
            }
            if(ballStage==1)dot(c,ballX,ballY,INK,"BALL");
            if(ballMatch!=null&&ballMatch.quality>=.35){
                Path trail=new Path();boolean first=true;
                for(float[] pt:ballTrail){if(first){trail.moveTo(X(pt[0]),Y(pt[1]));first=false;}else trail.lineTo(X(pt[0]),Y(pt[1]));}
                paint.setColor(0xff82b8ff);paint.setStrokeWidth(dp(2));paint.setStyle(Paint.Style.STROKE);c.drawPath(trail,paint);paint.setStyle(Paint.Style.FILL);
                dot(c,ballMatch.x,ballMatch.y,0xff82b8ff,"BALL");
            }
            if(calStage>=0)for(int i=0;i<taps.size();i++)dot(c,taps.get(i)[0],taps.get(i)[1],INK,Integer.toString(i+1));
        }
        private float WX(double x,double y){return X(stabilizer==null?x:stabilizer.x(x,y));}
        private float WY(double x,double y){return Y(stabilizer==null?y:stabilizer.y(x,y));}
        private void wheelDot(Canvas c,double angle,double radius,int color,String label){
            double x=wheel.x(angle,radius),y=wheel.y(angle,radius);
            dot(c,stabilizer==null?x:stabilizer.x(x,y),stabilizer==null?y:stabilizer.y(x,y),color,label);
        }
        private float X(double x){return bounds.left+(float)x*bounds.width();}
        private float Y(double y){return bounds.top+(float)y*bounds.height();}
        private void dot(Canvas c,double x,double y,int color,String text){
            paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));c.drawCircle(X(x),Y(y),dp(9),paint);paint.setStyle(Paint.Style.FILL);paint.setTextSize(dp(11));paint.setTextAlign(Paint.Align.LEFT);c.drawText(text,X(x)+dp(10),Y(y)-dp(5),paint);
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent e){
            if((calStage<0&&ballStage<0)||image==null)return false;
            if(e.getAction()==android.view.MotionEvent.ACTION_UP&&bounds.contains(e.getX(),e.getY())){
                tap((e.getX()-bounds.left)/bounds.width(),(e.getY()-bounds.top)/bounds.height());performClick();return true;
            }
            return true;
        }
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
