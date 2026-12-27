package io.github.yll0423.photopaste;
import android.app.Activity;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.nio.ByteBuffer;

/** Crop on the phone, with pixel coordinates referenced to the oriented, decoded image. */
public final class CropActivity extends Activity {
    static volatile byte[] staged;
    CropView image;
    TextView hint,send;
    boolean working;
    final int light=0xffbdf493;
    int dp(int p){return Math.round(getResources().getDisplayMetrics().density*p);}
    TextView button(String label,int fg,int sp){
        TextView t=new TextView(this);t.setText(label);t.setTextSize(sp);t.setTextColor(fg);
        t.setTypeface(Typeface.DEFAULT_BOLD);t.setGravity(Gravity.CENTER);
        t.setLayoutParams(new LinearLayout.LayoutParams(0,dp(49),1));return t;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(0xff0b201e);
        root.setOnApplyWindowInsetsListener((v,in)->{
            Insets pad=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            root.setPadding(pad.left,pad.top,pad.right,pad.bottom+dp(16));return in;});
        LinearLayout bar=new LinearLayout(this);
        TextView back=button("返回",Color.WHITE,15);back.setOnClickListener(v->{if(!working)finish();});bar.addView(back);
        bar.addView(button("框选拍题",light,17));TextView rotate=button("旋转 90°",Color.WHITE,14);
        bar.addView(rotate);rotate.setOnClickListener(v->{if(!working&&image.bitmap!=null)image.turn();});
        root.addView(bar,new LinearLayout.LayoutParams(-1,dp(56)));
        image=new CropView(this);root.addView(image,new LinearLayout.LayoutParams(-1,0,1));
        hint=button("正在载入…",0xffcfe4dd,13);root.addView(hint,new LinearLayout.LayoutParams(-1,dp(54)));
        LinearLayout row=new LinearLayout(this);row.setPadding(dp(12),0,dp(18),0);
        TextView reset=button("整张",Color.WHITE,15);row.addView(reset);
        reset.setOnClickListener(v->{if(!working&&image.bitmap!=null)image.full();});
        TextView again=button("重选",Color.WHITE,15);row.addView(again);
        again.setOnClickListener(v->{if(!working&&image.bitmap!=null)image.reset();});
        send=button("确认发送",0xff103e38,16);send.setBackground(MainActivity.box(light,dp(18)));
        send.setOnClickListener(v->commit());row.addView(send,new LinearLayout.LayoutParams(0,dp(49),1.55f));
        root.addView(row,new LinearLayout.LayoutParams(-1,-2));setContentView(root);
        byte[] raw=staged;staged=null;
        Uri uri=getIntent().getData();
        new Thread(()->{
            try{
                if(uri==null&&raw==null)throw new IllegalStateException();
                Bitmap source=NewPhotos.decode(uri==null?ImageDecoder.createSource(ByteBuffer.wrap(raw)):ImageDecoder.createSource(getContentResolver(),uri));
                runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){image.bitmap=source;image.layoutPhoto();image.reset();}else source.recycle();});
            }catch(Exception|OutOfMemoryError e){runOnUiThread(()->hint.setText("图片载入失败，请返回重试"));}
        },"ReadCrop").start();
    }
    void commit(){
        if(working||image.bitmap==null||image.fit.isEmpty())return;
        if(!LinkService.live()){hint.setText("电脑已断开，重新连接后可再试");return;}
        Rect r=image.pixels();Bitmap source=image.bitmap;
        if(r.width()<2||r.height()<2){hint.setText("请放大选区");return;}
        working=true;send.setText("正在处理…");
        new Thread(()->{
            boolean ok=false;Bitmap part=null;
            try{
                part=Bitmap.createBitmap(source,r.left,r.top,r.width(),r.height());
                byte[] bytes=NewPhotos.jpeg(part);
                if(!isFinishing()&&!isDestroyed())ok=LinkService.enqueue(new Packet(Packet.CROP,bytes));
            }catch(Exception|OutOfMemoryError ignored){}finally{if(part!=null&&part!=source)part.recycle();}
            final boolean sent=ok;
            runOnUiThread(()->{if(isDestroyed())return;working=false;send.setText("确认发送");
                if(sent){Toast.makeText(this,"选区已提交",Toast.LENGTH_SHORT).show();finish();}
                else hint.setText("没发出去，检查连接后再试");});
        },"SendSelection").start();
    }
    final class CropView extends View {
        Bitmap bitmap;
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final RectF fit=new RectF(),area=new RectF(),original=new RectF();
        float x0,y0;int drag;
        CropView(Context ctx){super(ctx);setBackgroundColor(0xff071312);setContentDescription("拖动框选图片，或拖动四角调整");}
        void layoutPhoto(){
            if(bitmap==null||getWidth()<1||getHeight()<1)return;
            float scale=Math.min((getWidth()-dp(18))/(float)bitmap.getWidth(),(getHeight()-dp(18))/(float)bitmap.getHeight());
            float w=bitmap.getWidth()*scale,h=bitmap.getHeight()*scale;
            fit.set((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);
        }
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){layoutPhoto();if(bitmap!=null)reset();}
        void reset(){area.setEmpty();hint.setText("在题目上画框，拖动四角微调");send.setText("发送整张");invalidate();}
        void full(){area.set(fit);changed();}
        void turn(){
            Matrix m=new Matrix();m.postRotate(90);
            try{
                Bitmap b=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),m,true);
                bitmap=b;layoutPhoto();reset();
            }catch(OutOfMemoryError e){hint.setText("内存不足，暂时无法旋转");}
        }
        static final int LEFT=1,TOP=2,RIGHT=4,BOTTOM=8,MOVE=16,NEW=32;
        float clamp(float v,float a,float b){return Math.min(b,Math.max(a,v));}
        Rect pixels(){
            RectF r=area.isEmpty()?fit:area;
            int w=bitmap.getWidth(),h=bitmap.getHeight();
            return new Rect(Math.max(0,Math.round((r.left-fit.left)*w/fit.width())),
                Math.max(0,Math.round((r.top-fit.top)*h/fit.height())),
                Math.min(w,Math.round((r.right-fit.left)*w/fit.width())),
                Math.min(h,Math.round((r.bottom-fit.top)*h/fit.height())));
        }
        void changed(){
            Rect p=pixels();hint.setText(p.width()+" × "+p.height()+" 像素    ·    拖动边角调整");
            send.setText(area.isEmpty()||area.equals(fit)?"发送整张":"发送选区");invalidate();
        }
        @Override protected void onDraw(Canvas canvas){
            if(bitmap==null||fit.isEmpty())return;
            pen.setStyle(Paint.Style.FILL);pen.setColor(Color.WHITE);canvas.drawBitmap(bitmap,null,fit,pen);
            if(area.isEmpty())return;
            pen.setColor(0xa1000a0b);
            canvas.drawRect(fit.left,fit.top,fit.right,area.top,pen);canvas.drawRect(fit.left,area.bottom,fit.right,fit.bottom,pen);
            canvas.drawRect(fit.left,area.top,area.left,area.bottom,pen);canvas.drawRect(area.right,area.top,fit.right,area.bottom,pen);
            pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp(3));pen.setColor(0x990c372c);canvas.drawRect(area,pen);
            pen.setStrokeWidth(dp(2));pen.setColor(light);canvas.drawRect(area,pen);
            pen.setStyle(Paint.Style.FILL);
            for(float x:new float[]{area.left,area.right})for(float y:new float[]{area.top,area.bottom}){
                pen.setColor(0xff125442);canvas.drawCircle(x,y,dp(8),pen);pen.setColor(light);canvas.drawCircle(x,y,dp(6),pen);}
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(working||bitmap==null||fit.isEmpty())return true;
            float x=clamp(e.getX(),fit.left,fit.right),y=clamp(e.getY(),fit.top,fit.bottom);
            float d=dp(22),mw=Math.min(dp(20),fit.width()),mh=Math.min(dp(20),fit.height());
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    original.set(area);x0=x;y0=y;drag=0;
                    if(!area.isEmpty()&&x>=area.left-d&&x<=area.right+d&&y>=area.top-d&&y<=area.bottom+d){
                        float l=Math.abs(x-area.left),r=Math.abs(x-area.right),u=Math.abs(y-area.top),b=Math.abs(y-area.bottom);
                        if(Math.min(l,r)<d)drag|=l<r?LEFT:RIGHT;
                        if(Math.min(u,b)<d)drag|=u<b?TOP:BOTTOM;
                        if(drag==0&&area.contains(x,y))drag=MOVE;
                    }
                    if(drag==0)drag=NEW;return true;
                case MotionEvent.ACTION_MOVE:case MotionEvent.ACTION_UP:
                    if(drag==NEW){
                        if(Math.abs(x-x0)>dp(3)||Math.abs(y-y0)>dp(3)){
                            area.set(Math.min(x,x0),Math.min(y,y0),Math.max(x,x0),Math.max(y,y0));
                        }
                    }else if(drag==MOVE){
                        area.set(original);area.offset(clamp(x-x0,fit.left-original.left,fit.right-original.right),
                            clamp(y-y0,fit.top-original.top,fit.bottom-original.bottom));
                    }else{
                        if((drag&LEFT)!=0)area.left=clamp(original.left+x-x0,fit.left,original.right-mw);
                        if((drag&RIGHT)!=0)area.right=clamp(original.right+x-x0,original.left+mw,fit.right);
                        if((drag&TOP)!=0)area.top=clamp(original.top+y-y0,fit.top,original.bottom-mh);
                        if((drag&BOTTOM)!=0)area.bottom=clamp(original.bottom+y-y0,original.top+mh,fit.bottom);
                    }
                    if(e.getActionMasked()==MotionEvent.ACTION_UP){
                        if(area.width()<mw||area.height()<mh){area.set(original);if(area.isEmpty()){reset();return true;}}
                        drag=0;
                    }
                    changed();return true;
                case MotionEvent.ACTION_CANCEL:area.set(original);drag=0;changed();return true;
            }
            return true;
        }
    }
}
