package com.ballgame.analyzer;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.hardware.camera2.*;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Size;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Comparator;

final class FrameSource {
    interface Listener {
        void frame(Bitmap bitmap,double seconds,long receivedNanos,long exposureNanos);
        void message(String message);
    }
    /** Decode every available YUV image, preserving MediaCodec presentation timestamps. */
    static final class Video implements AutoCloseable {
        private final Context context;
        private final Uri uri;
        private final Listener listener;
        private volatile boolean closed, playing;
        private boolean fast;
        private int steps;
        private final Object gate=new Object();
        private Thread thread;
        Video(Context c,Uri u,Listener l){context=c;uri=u;listener=l;}
        void start(){thread=new Thread(this::run,"video-decoder");thread.start();}
        void startFast(){fast=true;playing=true;start();}
        void play(){synchronized(gate){playing=true;steps=0;gate.notifyAll();}}
        void pause(){synchronized(gate){playing=false;steps=0;}}
        void step(){synchronized(gate){playing=false;steps=Math.min(1,steps+1);gate.notifyAll();}}
        boolean playing(){return playing;}
        public void close(){closed=true;synchronized(gate){gate.notifyAll();}if(thread!=null)thread.interrupt();}
        private boolean waitAfterFrame(long intervalMs) throws InterruptedException {
            synchronized(gate){
                while(!closed&&!playing&&steps==0)gate.wait();
                if(closed)return false;
                if(steps>0){steps--;return true;}
                if(intervalMs>0)gate.wait(Math.min(100,intervalMs));
                return !closed;
            }
        }
        private void run(){
            MediaExtractor extractor=new MediaExtractor();MediaCodec decoder=null;
            try{
                extractor.setDataSource(context,uri,null);
                MediaFormat format=null;String mime=null;
                for(int i=0;i<extractor.getTrackCount();i++){
                    MediaFormat f=extractor.getTrackFormat(i);String type=f.getString(MediaFormat.KEY_MIME);
                    if(type!=null&&type.startsWith("video/")){format=f;mime=type;extractor.selectTrack(i);break;}
                }
                if(format==null)throw new IllegalArgumentException("No video track found");
                int rotation=format.containsKey(MediaFormat.KEY_ROTATION)?format.getInteger(MediaFormat.KEY_ROTATION):0;
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
                decoder=MediaCodec.createDecoderByType(mime);
                decoder.configure(format,null,null,0);decoder.start();
                MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
                boolean inputDone=false,outputDone=false;long previous=-1,firstPts=Long.MIN_VALUE;int invalid=0;
                while(!closed&&!outputDone){
                    if(!inputDone){
                        int index=decoder.dequeueInputBuffer(10000);
                        if(index>=0){
                            ByteBuffer buf=decoder.getInputBuffer(index);if(buf==null)throw new IllegalStateException("Decoder input unavailable");
                            buf.clear();int count=extractor.readSampleData(buf,0);
                            if(count<0){decoder.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true;}
                            else{
                                decoder.queueInputBuffer(index,0,count,extractor.getSampleTime(),0);extractor.advance();
                            }
                        }
                    }
                    int index=decoder.dequeueOutputBuffer(info,10000);
                    if(index>=0){
                        Bitmap bmp=null;long pts=info.presentationTimeUs;
                        outputDone=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                        try{
                            if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                                try(Image image=decoder.getOutputImage(index)){
                                    if(image!=null)bmp=toBitmap(image,rotation);
                                }
                                if(bmp==null&&++invalid>5)throw new IllegalStateException("This codec does not expose YUV frames. Try a standard H.264 MP4.");
                            }
                        }finally{decoder.releaseOutputBuffer(index,false);}
                        if(bmp!=null){
                            if(firstPts==Long.MIN_VALUE)firstPts=pts;
                            if(fast&&pts-firstPts>30_000_000L){bmp.recycle();break;}
                            listener.frame(bmp,pts/1e6,SystemClock.elapsedRealtimeNanos(),0);
                            long interval=previous<0?33:Math.max(1,(pts-previous)/1000);
                            previous=pts;
                            if(!fast&&!waitAfterFrame(interval))break;
                        }
                    }
                }
                if(!closed)listener.message("End of recording. Rewind to review or import another video.");
            }catch(InterruptedException ignored){
                Thread.currentThread().interrupt();
            }catch(Exception e){if(!closed)listener.message("Video: "+e.getMessage());}
            finally{if(decoder!=null){try{decoder.stop();}catch(Exception ignored){}decoder.release();}extractor.release();}
        }
    }
    static final class Camera implements AutoCloseable {
        private final Context context;private final Listener listener;
        private HandlerThread thread;private Handler handler;
        private volatile boolean closed;
        private CameraDevice device;private CameraCaptureSession session;private ImageReader reader;
        Camera(Context c,Listener l){context=c;listener=l;}
        @SuppressLint("MissingPermission") void start(){
            thread=new HandlerThread("wheel-camera");thread.start();handler=new Handler(thread.getLooper());
            handler.post(()->{
                if(closed)return;
                try{
                    CameraManager manager=(CameraManager)context.getSystemService(Context.CAMERA_SERVICE);
                    String id=null;CameraCharacteristics chars=null;
                    for(String candidate:manager.getCameraIdList()){
                        CameraCharacteristics c=manager.getCameraCharacteristics(candidate);
                        if(c.get(CameraCharacteristics.LENS_FACING)==CameraCharacteristics.LENS_FACING_BACK){id=candidate;chars=c;break;}
                    }
                    if(id==null)throw new IllegalStateException("Rear camera unavailable");
                    Size[] sizes=chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(ImageFormat.YUV_420_888);
                    Size size=Arrays.stream(sizes).min(Comparator.comparingLong(s->Math.abs((long)s.getWidth()*s.getHeight()-640L*480))).orElseThrow(()->new IllegalStateException("No YUV output"));
                    int rotation=chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    Integer clock=chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
                    boolean realtime=clock!=null&&clock==CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME;
                    reader=ImageReader.newInstance(size.getWidth(),size.getHeight(),ImageFormat.YUV_420_888,3);
                    reader.setOnImageAvailableListener(r->{
                        try(Image img=r.acquireLatestImage()){
                            if(img==null||closed)return;
                            long now=SystemClock.elapsedRealtimeNanos(), ts=img.getTimestamp();
                            listener.frame(toBitmap(img,rotation),ts/1e9,now,realtime?ts:0);
                        }catch(Exception e){if(!closed)listener.message("Camera frame: "+e.getMessage());}
                    },handler);
                    manager.openCamera(id,new CameraDevice.StateCallback(){
                        @Override public void onOpened(CameraDevice d){
                            if(closed){d.close();return;}device=d;
                            try{
                                CaptureRequest.Builder request=d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                request.addTarget(reader.getSurface());
                                request.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                                d.createCaptureSession(Arrays.asList(reader.getSurface()),new CameraCaptureSession.StateCallback(){
                                    @Override public void onConfigured(CameraCaptureSession s){
                                        if(closed){s.close();return;}session=s;
                                        try{s.setRepeatingRequest(request.build(),null,handler);}
                                        catch(Exception e){listener.message("Camera capture: "+e.getMessage());}
                                    }
                                    @Override public void onConfigureFailed(CameraCaptureSession s){listener.message("Camera configuration failed");}
                                },handler);
                            }catch(Exception e){listener.message("Camera setup: "+e.getMessage());}
                        }
                        @Override public void onDisconnected(CameraDevice d){d.close();if(!closed)listener.message("Camera disconnected");}
                        @Override public void onError(CameraDevice d,int error){d.close();if(!closed)listener.message("Camera error "+error);}
                    },handler);
                }catch(Exception e){listener.message("Camera: "+e.getMessage());}
            });
        }
        public void close(){
            closed=true;
            if(handler!=null)handler.post(()->{
                if(session!=null)session.close();if(device!=null)device.close();if(reader!=null)reader.close();
                thread.quitSafely();
            });
        }
    }
    /** Handles independent row/pixel strides and crop offsets, sampling down to <=640px. */
    static Bitmap toBitmap(Image image,int rotation){
        Rect crop=image.getCropRect();int w=crop.width(),h=crop.height();
        int outW=Math.max(1,Math.round(w*Math.min(1f,640f/Math.max(w,h))));
        int outH=Math.max(1,Math.round(h*Math.min(1f,640f/Math.max(w,h))));
        Image.Plane[] p=image.getPlanes();if(p.length<3)throw new IllegalArgumentException("YUV planes unavailable");
        ByteBuffer y=p[0].getBuffer(),u=p[1].getBuffer(),v=p[2].getBuffer();
        int[] rgb=new int[outW*outH];
        for(int j=0;j<outH;j++){
            int py=crop.top+j*h/outH;
            for(int i=0;i<outW;i++){
                int px=crop.left+i*w/outW;
                int yy=(y.get(py*p[0].getRowStride()+px*p[0].getPixelStride())&255)-16;
                int uu=(u.get((py/2)*p[1].getRowStride()+(px/2)*p[1].getPixelStride())&255)-128;
                int vv=(v.get((py/2)*p[2].getRowStride()+(px/2)*p[2].getPixelStride())&255)-128;
                yy=Math.max(0,yy);
                int r=clip((298*yy+409*vv+128)>>8),g=clip((298*yy-100*uu-208*vv+128)>>8),b=clip((298*yy+516*uu+128)>>8);
                rgb[j*outW+i]=0xff000000|(r<<16)|(g<<8)|b;
            }
        }
        Bitmap bm=Bitmap.createBitmap(rgb,outW,outH,Bitmap.Config.ARGB_8888);
        if(rotation==0)return bm;
        Matrix m=new Matrix();m.postRotate(rotation);
        Bitmap rotated=Bitmap.createBitmap(bm,0,0,outW,outH,m,true);
        if(rotated!=bm)bm.recycle();return rotated;
    }
    private static int clip(int i){return Math.min(255,Math.max(0,i));}
}
