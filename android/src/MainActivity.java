package io.github.yll0423.photopaste;

import android.app.*;
import android.os.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.Settings;
import android.Manifest;
import java.nio.charset.StandardCharsets;

public final class MainActivity extends Activity {
    static final int INK=0xff113831,SUB=0xff506961,PAPER=0xfff2f6f3,GREEN=0xff104b44,LIME=0xffbcf58f;
    TextView headline,explanation,status,primary,secondary,foot,permissions,about,cameraToggle,screenToggle;
    LinearLayout wrap,choices,tools;
    final TextView[] durations=new TextView[3];
    int minutes=30;boolean camera=true,screens=false,crop=false;
    final Handler h=new Handler(Looper.getMainLooper());
    final Runnable tick=new Runnable(){public void run(){refresh();h.postDelayed(this,1000);}};
    final BroadcastReceiver listen=new BroadcastReceiver(){public void onReceive(Context c,Intent i){refresh();}};
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    static GradientDrawable box(int rgb,float radius){GradientDrawable bg=new GradientDrawable();bg.setColor(rgb);bg.setCornerRadius(radius);return bg;}
    LinearLayout stack(LinearLayout parent,int dir,int top){
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(dir);layout.setGravity(Gravity.CENTER_VERTICAL);
        if(parent!=null){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);parent.addView(layout,p);}return layout;
    }
    TextView label(LinearLayout parent,String text,int sp,int color,int top,boolean bold){
        TextView v=new TextView(this);v.setText(text);v.setTextSize(sp);v.setTextColor(color);
        if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLineSpacing(dp(2),1f);v.setIncludeFontPadding(false);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);parent.addView(v,p);
        return v;
    }
    void style(TextView v,int fg,int bg){
        v.setTextColor(fg);v.setGravity(Gravity.CENTER);
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33000000),box(bg,dp(14)),null));v.setFocusable(true);
    }
    TextView chip(LinearLayout parent,String text,int height,int size,int bg,int fg,View.OnClickListener action){
        TextView v=label(parent,text,size,fg,0,true);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(height),1);
        if(parent.getChildCount()>1)p.leftMargin=dp(8);v.setLayoutParams(p);v.setOnClickListener(action);style(v,fg,bg);return v;
    }
    void say(String message){runOnUiThread(()->{if(!isDestroyed())Toast.makeText(this,message,Toast.LENGTH_SHORT).show();});}
    void sub(LinearLayout parent,String title,String descr,View.OnClickListener click){
        LinearLayout card=stack(parent,1,0);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
        if(parent.getChildCount()>1)p.leftMargin=dp(9);card.setLayoutParams(p);
        card.setPadding(dp(13),dp(14),dp(13),dp(14));
        card.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x22000000),box(Color.WHITE,dp(16)),null));
        label(card,title,16,INK,0,true);label(card,descr,12,SUB,5,false);
        card.setOnClickListener(click);card.setFocusable(true);
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        SharedPreferences prefs=getSharedPreferences("options",0);
        minutes=prefs.getInt("mins",30);camera=prefs.getBoolean("camera",true);screens=false;
        if(LinkService.active!=null){camera=LinkService.cameraWatch;screens=LinkService.screenWatch;}
        getWindow().setStatusBarColor(PAPER);getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        getWindow().setDecorFitsSystemWindows(false);
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(PAPER);scroll.setFillViewport(true);
        wrap=stack(null,1,0);wrap.setGravity(Gravity.TOP);scroll.addView(wrap,new ScrollView.LayoutParams(-1,-2));
        scroll.setOnApplyWindowInsetsListener((v,x)->{
            Insets pad=x.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            wrap.setPadding(dp(18)+pad.left,dp(17)+pad.top,dp(18)+pad.right,dp(19)+pad.bottom);return x;});
        LinearLayout brand=stack(wrap,0,0);
        ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.camera);
        brand.addView(icon,new LinearLayout.LayoutParams(dp(36),dp(36)));
        label(brand,"  拍贴",21,INK,0,true).setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        TextView tag=label(brand,"手机热点   /   2.1",12,GREEN,0,true);tag.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        tag.setPadding(dp(12),dp(6),dp(12),dp(6));tag.setBackground(box(0xffdceee4,dp(20)));
        LinearLayout hero=stack(wrap,1,17);hero.setPadding(dp(19),dp(17),dp(19),dp(17));hero.setBackground(box(GREEN,dp(22)));
        status=label(hero,"",12,LIME,0,true);headline=label(hero,"",24,Color.WHITE,10,true);
        explanation=label(hero,"",14,0xffd6e9e1,7,false);explanation.setMinLines(2);
        choices=stack(wrap,1,17);
        label(choices,"自动接收哪些新图片",15,INK,0,true);
        LinearLayout flags=stack(choices,0,10);
        cameraToggle=chip(flags,"",46,14,LIME,INK,v->{camera=!camera;flags();});
        screenToggle=chip(flags,"",46,14,Color.WHITE,INK,v->{screens=!screens;flags();});
        about=label(choices,"",12,SUB,9,false);
        label(choices,"本次连接时长",15,INK,17,true);
        LinearLayout times=stack(choices,0,9);
        for(int k=0;k<3;k++){int n=15<<k;durations[k]=chip(times,n+" 分钟",44,14,Color.WHITE,INK,v->{minutes=n;flags();});}
        tools=stack(wrap,1,13);
        LinearLayout capture=stack(tools,0,0);
        chip(capture,"无痕快拍",55,17,LIME,INK,v->take(false));
        chip(capture,"框选拍题",55,17,LIME,INK,v->take(true));
        LinearLayout line=stack(tools,0,9);
        sub(line,"原生相机","照片会存入相册",v->{
            if(!LinkService.cameraWatch){say("本次未开相机同步，请停止后勾选「相机」。");return;}
            try{startActivity(new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));}catch(Exception e){say("请手动打开相机");}
        });
        sub(line,"从相册选图","直接发送或框选",v->pickImage());
        line=stack(tools,0,9);
        sub(line,"发送文字","粘贴或直接输入",v->sendText());
        sub(line,"发送文件","由电脑确认保存",v->pickFile());
        TextView clear=label(tools,"清空电脑端拍贴图片",14,GREEN,12,true);style(clear,GREEN,0xffdeede4);clear.setMinHeight(dp(44));
        clear.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("清空拍贴图片？")
            .setMessage("清除电脑拍贴的图片历史和当前由它写入的剪贴板图片。原相册、已存文件与其他软件复制的内容均保留。")
            .setPositiveButton("清空",(d,i)->queue(new Packet(Packet.CLEAR,new byte[0]))).setNegativeButton("取消",null).show());
        primary=label(wrap,"",17,Color.WHITE,17,true);primary.setMinHeight(dp(51));
        primary.setOnClickListener(v->{if(LinkService.active==null)ask();else stopService(new Intent(this,LinkService.class));});
        secondary=label(wrap,"发送测试图",15,GREEN,9,true);style(secondary,GREEN,0xffdcece3);secondary.setMinHeight(dp(45));
        secondary.setOnClickListener(v->{if(LinkService.active==null)begin(Transport.TEST);});
        LinearLayout help=stack(wrap,1,15);help.setPadding(dp(15),dp(14),dp(15),dp(13));help.setBackground(box(Color.WHITE,dp(16)));
        label(help,"拍完在电脑按 Ctrl + V",14,INK,0,true);
        label(help,"快拍和框选不存相册。开启自动接收时，需要「所有照片」权限识别新图。系统相机原图保留，结束后不补传。",13,SUB,5,false);
        permissions=label(help,"管理照片、相机与通知权限  ›",13,GREEN,8,true);permissions.setPadding(0,dp(5),0,dp(5));
        permissions.setOnClickListener(v->openSettings());
        foot=label(wrap,"",12,SUB,14,false);foot.setGravity(Gravity.CENTER);
        setContentView(scroll);
        foot.setMinHeight(dp(44));
        foot.setOnClickListener(v->{
            if(LinkService.active!=null){say("请先停止同步");return;}
            if(!Transport.prefs(this).contains("pin"))return;
            new AlertDialog.Builder(this).setTitle("解除与电脑的配对？")
                .setMessage("请同时右键电脑托盘的拍贴图标，选择「解除配对」。下次连接要重新核对配对码。")
                .setNegativeButton("取消",null).setPositiveButton("解除配对",(d,i)->{
                    if(LinkService.active==null){
                        if(!Transport.prefs(this).edit().clear().commit())say("保存失败，请重试");
                        shown=-1;refresh();
                    }
                }).show();
        });
        flags();refresh();
    }
    void flags(){
        cameraToggle.setText(camera?"✓  相机":"相机   关");screenToggle.setText(screens?"✓  截图":"截图   关");
        style(cameraToggle,INK,camera?LIME:Color.WHITE);style(screenToggle,INK,screens?LIME:Color.WHITE);
        about.setText(screens?"会同步本次所有新截图，结束后自动关闭此选项。":camera?"只接收系统相机目录新图，截图不同步。":"只用快拍、框选和手动发送，无需访问整个相册。");
        for(int i=0;i<3;i++)style(durations[i],INK,minutes==(15<<i)?LIME:Color.WHITE);
    }
    void queue(Packet p){say(LinkService.enqueue(p)?"已交给拍贴发送":"请先连接电脑或等待传输完成");}
    void take(boolean isCrop){
        if(!LinkService.live()){say("等待电脑连接");return;}crop=isCrop;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.CAMERA},22);return;}
        startActivity(new Intent(this,CaptureActivity.class).putExtra("crop",crop));
    }
    void sendText(){
        EditText input=new EditText(this);input.setHint("长按粘贴，或输入文字");input.setMinLines(2);input.setMaxLines(8);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100000)});
        LinearLayout group=stack(null,1,0);group.setPadding(dp(22),0,dp(22),0);group.addView(input,new LinearLayout.LayoutParams(-1,-2));
        new AlertDialog.Builder(this).setTitle("复制到电脑剪贴板").setView(group)
            .setPositiveButton("发送",(d,b)->{String txt=input.getText().toString();if(!txt.isEmpty())queue(new Packet(Packet.TEXT,txt.getBytes(StandardCharsets.UTF_8)));})
            .setNegativeButton("取消",null).show();
    }
    void pickImage(){
        new AlertDialog.Builder(this).setTitle("选择一张图片").setItems(new String[]{"直接发到电脑","框选一部分再发"},(d,i)->{
            Intent pick=Build.VERSION.SDK_INT>=33?new Intent(MediaStore.ACTION_PICK_IMAGES):new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
            try{startActivityForResult(pick.setType("image/*"),i==0?31:32);}
            catch(Exception ex){startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),i==0?31:32);}
        }).show();
    }
    void pickFile(){
        try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),33);}
        catch(Exception ex){say("请启用系统文件选择器");}
    }
    @Override protected void onActivityResult(int code,int ok,Intent data){
        super.onActivityResult(code,ok,data);
        if(ok!=RESULT_OK||data==null||data.getData()==null)return;
        final Uri uri=data.getData();
        if(code==32){startActivity(new Intent(this,CropActivity.class).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));return;}
        if(code!=31&&code!=33)return;
        new Thread(()->{try{
            Packet p=code==31?new Packet(Packet.PICK,NewPhotos.encode(ImageDecoder.createSource(getContentResolver(),uri))):Packet.document(this,uri);
            queue(p);
        }catch(Exception e){say(code==31?"无法读取这张图":"请选择大小明确、不超过 100 MB 的本地文件");}},"ManualSend").start();
    }
    void openSettings(){startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
    static MainActivity visible;
    private AlertDialog pairingDialog;
    void confirm(String code,java.util.concurrent.CompletableFuture<Boolean> result){
        if(isFinishing()||isDestroyed()||result.isDone()){result.complete(false);return;}
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("核对电脑上的配对码")
            .setMessage(code+"\n\n只有两端的四组字符完全一致，才在两端确认。请勿接受陌生设备。")
            .setNegativeButton("取消",(d,i)->result.complete(false))
            .setPositiveButton("完全一致",(d,i)->result.complete(true))
            .setOnDismissListener(d->result.complete(false)).create();
        pairingDialog=dialog;
        dialog.show();
        result.whenComplete((v,e)->h.post(()->{
            if(dialog.isShowing())dialog.dismiss();
            if(pairingDialog==dialog)pairingDialog=null;
        }));
    }
    void begin(int mode){
        primary.setEnabled(false);secondary.setEnabled(false);
        if(mode==Transport.LIVE)getSharedPreferences("options",0).edit().putBoolean("camera",camera).putInt("mins",minutes).apply();
        try{startForegroundService(new Intent(this,LinkService.class).putExtra("mode",mode).putExtra("minutes",minutes)
            .putExtra("camera",camera).putExtra("screens",screens));}
        catch(Exception e){say("请允许拍贴在前台运行后再试");}
    }
    void ask(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
            &&!getPreferences(0).getBoolean("noticeAsked",false)){
            getPreferences(0).edit().putBoolean("noticeAsked",true).apply();requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},20);return;}
        if((camera||screens)&&!LinkService.allowed(this)){
            String[] ps=Build.VERSION.SDK_INT>=34?new String[]{LinkService.readPermission(),Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}:new String[]{LinkService.readPermission()};
            requestPermissions(ps,21);return;
        }
        begin(Transport.LIVE);
    }
    @Override public void onRequestPermissionsResult(int code,String[] ps,int[] results){
        super.onRequestPermissionsResult(code,ps,results);
        if(code==20)ask();
        if(code==21){
            if(LinkService.allowed(this))begin(Transport.LIVE);
            else new AlertDialog.Builder(this).setTitle("自动接收需要照片权限")
                 .setMessage("「仅选中的照片」无法包括将来新拍的照片。可以在设置中选「允许所有照片」，也可以关闭自动接收，只用快拍和手动发送。")
                 .setPositiveButton("去设置",(d,i)->openSettings()).setNeutralButton("仅手动",(d,i)->{camera=false;screens=false;flags();begin(Transport.LIVE);})
                 .setNegativeButton("稍后",null).show();
        }
        if(code==22){
            if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)take(crop);
            else say("只有无痕快拍和框选拍题需要相机权限。");
        }
    }
    int shown=-1;
    void refresh(){
        if(headline==null)return;
        int s=LinkService.state;boolean live=s==2&&LinkService.mode==Transport.LIVE;
        long left=Math.max(0,(LinkService.end-SystemClock.elapsedRealtime()+999)/1000);
        String kind=LinkService.cameraWatch?(LinkService.screenWatch?"相机 + 截图":"相机同步"):(LinkService.screenWatch?"截图同步":"手动发送");
        status.setText(s==0?"●  已暂停":(s==1?"◌  正在连接":"●  "+(live?kind:"热点测试"))+"    ·    "+String.format(java.util.Locale.ROOT,"%02d:%02d",left/60,left%60));
        headline.setText(LinkService.title);explanation.setText(LinkService.detail);
        primary.setEnabled(true);secondary.setEnabled(true);
        int display=live?3:s;
        if(display==shown)return;
        if(s==0&&shown>0){screens=false;flags();}
        shown=display;
        choices.setVisibility(s==0?View.VISIBLE:View.GONE);
        tools.setVisibility(live?View.VISIBLE:View.GONE);
        primary.setText(s==0?"开始同步":live?"停止同步":"取消连接");
        secondary.setVisibility(s==0?View.VISIBLE:View.GONE);
        style(primary,s==0?Color.WHITE:0xffa7382a,s==0?GREEN:0xfffce7e2);
        String ap=Transport.hotspotIP();
        foot.setText(Transport.tag(this)+(s==0&&Transport.prefs(this).contains("pin")?"   ·   解除配对":ap.isEmpty()?"":"     ·     "+ap));
    }
    @Override protected void onResume(){super.onResume();visible=this;h.post(tick);}
    @Override protected void onPause(){if(visible==this)visible=null;if(pairingDialog!=null)pairingDialog.dismiss();h.removeCallbacks(tick);super.onPause();}
    @Override protected void onStart(){
        super.onStart();IntentFilter f=new IntentFilter("io.github.yll0423.photopaste.SHOW");
        if(Build.VERSION.SDK_INT>=33)registerReceiver(listen,f,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(listen,f);
    }
    @Override protected void onStop(){unregisterReceiver(listen);super.onStop();}
}
