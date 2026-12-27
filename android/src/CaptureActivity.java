package io.github.yll0423.photopaste;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.hardware.camera2.*;
import android.media.*;
import android.os.*;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.*;
import android.content.pm.PackageManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.hardware.camera2.params.MeteringRectangle;

/** An explicit, visible, back-camera session. All frames stay in RAM. */
public final class CaptureActivity extends Activity implements TextureView.SurfaceTextureListener {
    boolean crop,live,busy;
    int rotation=90,deviceAngle=0,generation,shot;
    TextureView preview;
    FrameLayout frame;
    TextView label,mode,shutter;
    ImageReader photos;
    CameraDevice device;
    CameraCaptureSession session;
    Surface screen;
    CameraCharacteristics info;
    CaptureRequest.Builder stream;
    OrientationEventListener orient;
    final Handler main=new Handler(Looper.getMainLooper());
    static final int LIME=0xffbcf58f;
    int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    TextView button(String text,int sp,int color,int height){
        TextView v=new TextView(this);v.setText(text);v.setTextColor(color);v.setTextSize(sp);v.setGravity(Gravity.CENTER);
        v.setTypeface(Typeface.DEFAULT_BOLD);v.setLayoutParams(new LinearLayout.LayoutParams(0,dp(height),1));return v;
    }
    void setMode(){
        mode.setText(crop?"框选拍题":"无痕快拍");shutter.setContentDescription(mode.getText());
        label.setText(crop?"拍后框选，确认后发送":"点按快门或音量键，直接传到电脑");
    }
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);crop=getIntent().getBooleanExtra("crop",false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout base=new LinearLayout(this);base.setOrientation(1);base.setBackgroundColor(0xff0c211e);
        base.setOnApplyWindowInsetsListener((v,in)->{
            Insets a=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            base.setPadding(a.left,a.top,a.right,a.bottom);return in;});
        LinearLayout header=new LinearLayout(this);
        TextView back=button("返回",15,Color.WHITE,58);back.setOnClickListener(v->finish());
        header.addView(back);mode=button("",17,LIME,58);header.addView(mode);
        TextView change=button("切换模式",13,Color.WHITE,58);header.addView(change);
        change.setOnClickListener(v->{if(!busy){crop=!crop;setMode();}});
        base.addView(header,new LinearLayout.LayoutParams(-1,-2));
        frame=new FrameLayout(this);frame.setBackgroundColor(Color.BLACK);
        preview=new TextureView(this);preview.setSurfaceTextureListener(this);frame.addView(preview);
        base.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        label=button("",13,Color.WHITE,50);base.addView(label,new LinearLayout.LayoutParams(-1,dp(50)));
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER);
        TextView inner=button("",17,0xff104b44,76);
        inner.setBackground(MainActivity.box(LIME,dp(48)));
        shutter=inner;shutter.setOnClickListener(v->snap());
        controls.addView(inner,new LinearLayout.LayoutParams(dp(74),dp(74)));
        base.addView(controls,new LinearLayout.LayoutParams(-1,dp(93)));
        base.addView(button("仅发送图片   ·   不写入相册",12,0xffaed0c3,42),new LinearLayout.LayoutParams(-1,dp(42)));
        setMode();setContentView(base);
        preview.setOnTouchListener((v,e)->{if(e.getAction()==MotionEvent.ACTION_UP)focus(e.getX(),e.getY());return true;});
        orient=new OrientationEventListener(this){public void onOrientationChanged(int angle){
            if(angle!=ORIENTATION_UNKNOWN)deviceAngle=((angle+45)/90*90)%360;}};
    }
    public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){open();}
    public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
    public void onSurfaceTextureUpdated(SurfaceTexture t){}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture t){closeCamera();return true;}
    @Override protected void onResume(){super.onResume();live=true;orient.enable();if(preview.isAvailable())open();}
    @Override protected void onPause(){live=false;orient.disable();closeCamera();super.onPause();}
    void closeCamera(){
        generation++;busy=false;
        if(session!=null)session.close();session=null;
        if(device!=null)device.close();device=null;
        if(photos!=null)photos.close();photos=null;
        if(screen!=null)screen.release();screen=null;stream=null;
        main.removeCallbacksAndMessages(null);
    }
    @Override public boolean onKeyDown(int code,KeyEvent e){
        if(code==KeyEvent.KEYCODE_VOLUME_UP||code==KeyEvent.KEYCODE_VOLUME_DOWN){
            if(e.getRepeatCount()==0)snap();return true;
        }return super.onKeyDown(code,e);
    }
    @Override public boolean onKeyUp(int code,KeyEvent e){
        if(code==KeyEvent.KEYCODE_VOLUME_UP||code==KeyEvent.KEYCODE_VOLUME_DOWN)return true;
        return super.onKeyUp(code,e);
    }
    Size select(Size[] sizes,double ratio,int width){
        Size best=null;double min=Double.MAX_VALUE;
        for(Size s:sizes){double cost=Math.abs(s.getWidth()/(double)s.getHeight()-ratio)*8+
            Math.abs(Math.log(s.getWidth()/(double)width))+(s.getWidth()>4352?12:0);
            if(cost<min){min=cost;best=s;}}
        return best;
    }
    void trouble(){if(live){busy=false;label.setText("相机不可用，请返回后重试");}}
    void open(){
        if(!live||device!=null||checkSelfPermission(android.Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;
        final int gen=++generation;
        try{
            CameraManager mgr=getSystemService(CameraManager.class);
            String selected=null;
            for(String id:mgr.getCameraIdList()){
                CameraCharacteristics spec=mgr.getCameraCharacteristics(id);
                if(Objects.equals(spec.get(CameraCharacteristics.LENS_FACING),CameraCharacteristics.LENS_FACING_BACK)){
                    selected=id;info=spec;break;
                }
            }
            if(selected==null){trouble();return;}
            rotation=info.get(CameraCharacteristics.SENSOR_ORIENTATION);
            StreamConfigurationMap maps=info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size js=select(maps.getOutputSizes(ImageFormat.JPEG),4d/3,3072);
            Size ps=select(maps.getOutputSizes(SurfaceTexture.class),js.getWidth()/(double)js.getHeight(),1440);
            SurfaceTexture tex=preview.getSurfaceTexture();tex.setDefaultBufferSize(ps.getWidth(),ps.getHeight());
            double ar=ps.getHeight()/(double)ps.getWidth();
            int pw=Math.min(frame.getWidth(),Math.max(1,(int)(frame.getHeight()*ar)));
            preview.setLayoutParams(new FrameLayout.LayoutParams(pw,(int)(pw/ar),Gravity.CENTER));
            screen=new Surface(tex);
            photos=ImageReader.newInstance(js.getWidth(),js.getHeight(),ImageFormat.JPEG,2);
            photos.setOnImageAvailableListener(reader->{
                if(!live||gen!=generation)return;
                try(Image photo=reader.acquireLatestImage()){
                    if(photo==null)return;
                    ByteBuffer buf=photo.getPlanes()[0].getBuffer();byte[] jpeg=new byte[buf.remaining()];buf.get(jpeg);
                    if(crop) {
                        CropActivity.staged=jpeg;
                        startActivity(new Intent(this,CropActivity.class));return;
                    }
                    new Thread(()->{
                        boolean ok=false;
                        try{
                            byte[] fresh=NewPhotos.encode(ImageDecoder.createSource(ByteBuffer.wrap(jpeg)));
                            ok=LinkService.enqueue(new Packet(Packet.SNAP,fresh));
                        }catch(Exception ignored){}
                        final boolean sent=ok;
                        main.post(()->{
                            if(gen!=generation)return;
                            busy=false;label.setText(sent?"已提交  ·  可继续拍照":"发送未完成，请检查连接");
                            main.postDelayed(()->{if(!busy&&gen==generation)setMode();},1750);
                        });
                    },"QuickPhoto").start();
                }catch(Exception ex){busy=false;label.setText("拍摄失败，请再试一次");}
            },main);
            mgr.openCamera(selected,new CameraDevice.StateCallback(){
                @Override public void onOpened(CameraDevice d){
                    if(!live||gen!=generation){d.close();return;}
                    device=d;
                    try{
                        stream=d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);stream.addTarget(screen);
                        stream.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                        d.createCaptureSession(Arrays.asList(screen,photos.getSurface()),new CameraCaptureSession.StateCallback(){
                            @Override public void onConfigured(CameraCaptureSession s){
                                if(!live||gen!=generation){s.close();return;}session=s;
                                try{s.setRepeatingRequest(stream.build(),null,main);setMode();android.util.Log.i("PhotoPaste","Camera preview ready");}
                                catch(Exception e){trouble();}
                            }
                            @Override public void onConfigureFailed(CameraCaptureSession s){if(gen==generation)trouble();}
                        },main);
                    }catch(Exception e){trouble();}
                }
                @Override public void onDisconnected(CameraDevice d){d.close();if(gen==generation)trouble();}
                @Override public void onError(CameraDevice d,int error){d.close();if(gen==generation)trouble();}
            },main);
        }catch(Exception ex){trouble();}
    }
    void focus(float x,float y){
        if(busy||stream==null||session==null)return;
        try{
            Rect active=info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if(active==null||info.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)<1)return;
            float rx=x/preview.getWidth(),ry=y/preview.getHeight();
            int w=active.width(),h=active.height();int s=Math.min(w,h)/12;
            int cx=active.left+(int)((rotation==90?ry:1-ry)*w),cy=active.top+(int)((rotation==90?1-rx:rx)*h);
            Rect region=new Rect(Math.max(active.left,cx-s),Math.max(active.top,cy-s),Math.min(active.right,cx+s),Math.min(active.bottom,cy+s));
            stream.set(CaptureRequest.CONTROL_AF_REGIONS,new MeteringRectangle[]{new MeteringRectangle(region,900)});
            stream.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_AUTO);
            stream.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_START);session.capture(stream.build(),null,main);
            stream.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            session.setRepeatingRequest(stream.build(),null,main);
            label.setText("已选择对焦点");
            main.postDelayed(()->{try{
                if(stream==null||session==null||busy)return;
                stream.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                session.setRepeatingRequest(stream.build(),null,main);setMode();
            }catch(Exception ignored){}},2500);
        }catch(Exception ignored){}
    }
    void snap(){
        if(busy||session==null||!live)return;
        if(!LinkService.live()){label.setText("请先连接电脑");return;}
        busy=true;label.setText("正在拍摄…");int gen=generation,attempt=++shot;
        try{
            CaptureRequest.Builder req=device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            req.addTarget(photos.getSurface());req.set(CaptureRequest.JPEG_ORIENTATION,(rotation+deviceAngle+360)%360);
            req.set(CaptureRequest.JPEG_QUALITY,(byte)97);
            req.set(CaptureRequest.CONTROL_AF_MODE,stream.get(CaptureRequest.CONTROL_AF_MODE));
            MeteringRectangle[] region=stream.get(CaptureRequest.CONTROL_AF_REGIONS);
            if(region!=null)req.set(CaptureRequest.CONTROL_AF_REGIONS,region);
            session.capture(req.build(),new CameraCaptureSession.CaptureCallback(){
                @Override public void onCaptureFailed(CameraCaptureSession s,CaptureRequest r,CaptureFailure f){
                    if(gen==generation){busy=false;label.setText("相机忙，请再试一次");}
                }
            },main);
            main.postDelayed(()->{if(gen==generation&&attempt==shot&&busy){busy=false;label.setText("请重试");}},6000);
        }catch(Exception ex){busy=false;label.setText("拍摄失败，请再试一次");}
    }
}
