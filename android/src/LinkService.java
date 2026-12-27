package io.github.yll0423.photopaste;

import android.app.*;
import android.os.*;
import android.content.*;
import android.content.pm.*;
import android.Manifest;
import android.util.Log;
import java.io.IOException;

public final class LinkService extends Service {
    static final int NOTICE=47561;
    static final String CHANNEL="session1";
    static volatile LinkService active;
    static volatile int state; // 0 idle, 1 waiting, 2 online
    static volatile String title="准备连接",detail="电脑连上本机热点后，打开电脑上的「拍贴」。";
    static volatile int count,mode;
    static volatile long end;
    static String readPermission(){
        return Build.VERSION.SDK_INT>=33?Manifest.permission.READ_MEDIA_IMAGES:Manifest.permission.READ_EXTERNAL_STORAGE;
    }
    static boolean allowed(Context c){return c.checkSelfPermission(readPermission())==PackageManager.PERMISSION_GRANTED;}
    static void ui(Context c){c.sendBroadcast(new Intent("io.github.yll0423.photopaste.SHOW").setPackage(c.getPackageName()));}
    final Handler main=new Handler(Looper.getMainLooper());
    volatile Transport link;
    volatile NewPhotos watcher;
    volatile Thread thread;
    volatile boolean ended,connected;
    int runMode;
    static volatile boolean cameraWatch=true,screenWatch=false;
    final java.util.concurrent.ArrayBlockingQueue<Packet> sendQ=new java.util.concurrent.ArrayBlockingQueue<>(8);
    int sending;
    static boolean live(){LinkService l=active;return state==2&&mode==Transport.LIVE&&l!=null&&l.connected&&!l.ended;}
    static boolean enqueue(Packet p) {
        LinkService service=active;
        if(service==null||!service.connected||service.ended||service.runMode!=Transport.LIVE)return false;
        synchronized(service.sendQ){
            int bytes=p.type==Packet.FILE?0:p.length;
            for(Packet j:service.sendQ)if(j.type!=Packet.FILE)bytes+=j.length;
            if(service.ended||!service.connected||bytes>24*1024*1024||!service.sendQ.offer(p))return false;
        }
        NewPhotos w=service.watcher;
        if(w!=null)w.changes.offer(true);
        return true;
    }
    public IBinder onBind(Intent i){return null;}
    @Override public void onCreate(){
        super.onCreate();
        NotificationChannel ch=new NotificationChannel(CHANNEL,"同步状态",NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }
    Notification notice(){
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,LinkService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.notify)
             .setContentTitle("拍贴 · "+title).setContentText(detail).setContentIntent(open).setOngoing(true)
             .setOnlyAlertOnce(true).setShowWhen(false).setVisibility(Notification.VISIBILITY_PRIVATE)
             .addAction(new Notification.Action.Builder(null,"停止同步",stop).build());
        if(Build.VERSION.SDK_INT>=31)b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }
    void update(int code,String t,String d){
        main.post(()->{
            if(ended||active!=this)return;
            state=code;title=t;detail=d;ui(this);
            getSystemService(NotificationManager.class).notify(NOTICE,notice());
        });
    }
    void finishSession(String t,String d){
        main.post(()->{
            if(ended||active!=this)return;
            title=t;detail=d;terminate();stopSelf();
        });
    }
    void terminate(){
        ended=true;
        sendQ.clear();connected=false;
        main.removeCallbacksAndMessages(null);
        if(active==this){state=0;end=0;active=null;}
        Transport l=link;if(l!=null)l.close();
        NewPhotos w=watcher;if(w!=null)w.close();
        Thread th=thread;if(th!=null)th.interrupt();
        stopForeground(true);ui(this);
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null||"STOP".equals(intent.getAction())){
            title="同步已停止";detail="未连接期间的照片不会补传。";terminate();stopSelf();return START_NOT_STICKY;
        }
        if(active!=null)return START_NOT_STICKY;
        ended=false;active=this;runMode=mode=intent.getIntExtra("mode",Transport.LIVE);
        cameraWatch=intent.getBooleanExtra("camera",true);
        screenWatch=intent.getBooleanExtra("screens",false);
        int minutes=Math.min(120,Math.max(1,intent.getIntExtra("minutes",30)));
        count=0;state=1;title="正在连接";detail="请保持手机热点开启，电脑连接该热点。";
        end=SystemClock.elapsedRealtime()+(runMode==Transport.LIVE?minutes*60000L:180000L);
        startForeground(NOTICE,notice(),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        ui(this);
        main.postDelayed(()->finishSession("本次已结束","已到设定时间。再次开始只接收新照片。"),Math.max(0,end-SystemClock.elapsedRealtime()));
        thread=new Thread(this::work,"PhotoPaste-Link");thread.start();
        return START_NOT_STICKY;
    }
    void work(){
        try {
            Transport t=new Transport(this,runMode,new Transport.Events(){
                public void waiting(String reason){if(!ended)update(1,"等待电脑",reason+"。");}
                public boolean approve(String code) throws InterruptedException {
                    java.util.concurrent.CompletableFuture<Boolean> result=new java.util.concurrent.CompletableFuture<>();
                    main.post(()->{
                        if(ended||active!=LinkService.this||MainActivity.visible==null)result.complete(false);
                        else MainActivity.visible.confirm(code,result);
                    });
                    try{return result.get(95,java.util.concurrent.TimeUnit.SECONDS)&&!ended;}
                    catch(java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e){return false;}
                    finally{result.complete(false);}
                }
                public void online(){
                    if(runMode==Transport.LIVE){
                        if((cameraWatch||screenWatch)&&!allowed(LinkService.this)){finishSession("需要照片权限","在权限设置里选择允许所有照片，才能识别后续新拍的照片。");return;}
                        if(cameraWatch||screenWatch)watcher=new NewPhotos(LinkService.this,cameraWatch,screenWatch);
                        connected=true;
                        update(2,"已连接电脑",cameraWatch?"可以用系统相机或下方快拍。":"只同步本次已选的内容。");
                    }else update(2,"正在测试","正在向电脑发送测试图。");
                    Log.i("PhotoPaste","Wireless link ready, mode="+runMode);
                }
                public Packet next() throws Exception{
                    if(ended)throw new InterruptedException();
                    if(runMode!=Transport.LIVE){sending=Packet.TEST;return new Packet(Packet.TEST,NewPhotos.testCard());}
                    if(!connected)throw new IllegalStateException();
                    try {
                        Packet p=sendQ.poll();
                        if(p==null){
                            if(watcher!=null)p=watcher.next();else p=sendQ.poll(950,java.util.concurrent.TimeUnit.MILLISECONDS);
                        }
                        if(p==null)p=sendQ.poll();
                        if(p!=null){sending=p.type;if(sending==Packet.FILE)update(2,"请在电脑选择保存位置","文件只会在确认后传输。");}
                        return p;
                    }catch(SecurityException denied){finishSession("请检查照片权限","重新授权后可继续。");throw denied;}
                    catch(IOException err){update(2,"照片读取失败","请尝试普通拍照模式。");return null;}
                    catch(RuntimeException e){Log.w("PhotoPaste","Media query: "+e.getClass().getSimpleName());finishSession("无法读取相册","请确认照片权限后重试。");throw e;}
                }
                public void received(int type,String message){
                    Log.i("PhotoPaste","Received "+type);
                    update(2,"已从电脑接收",message);
                }
                public void delivery(int r){
                    Log.i("PhotoPaste","Delivery "+sending+": "+(r=='K'?"OK":"ERR"));
                    if(runMode!=Transport.LIVE) {
                        if(r=='K')finishSession("热点测试成功","在电脑按 Ctrl + V 可粘贴测试图。");
                        else finishSession("未能复制","请稍后重试。");
                    }else if(r=='K'){
                        if(sending==Packet.CLEAR)update(2,"电脑拍贴图片已清空","没有改动系统相册和已保存文件。");
                        else if(sending==Packet.TEXT)update(2,"文字已到电脑","按 Ctrl + V 粘贴。");
                        else if(sending==Packet.FILE)update(2,"文件已传到电脑","保存在你刚才选择的位置。");
                        else {count++;update(2,"已同步 "+count+" 张","电脑可直接粘贴，图片历史可一键清空。");}
                    }else if(r=='N')update(2,"已取消","电脑没有接收这次传输。");
                    else update(2,"操作未完成","请在电脑上检查后重试。");
                }
                public void gone(){
                    connected=false;sendQ.clear();
                    NewPhotos w=watcher;watcher=null;if(w!=null)w.close();
                    if(!ended && runMode==Transport.LIVE)update(1,"等待重连","连接中断，暂停接收照片。");
                }
                public void failed(String reason){finishSession("连接未完成",reason);}
            });
            link=t;
            if(ended)t.close();else t.run();
        }catch(Exception problem){Log.w("PhotoPaste","Link: "+problem.getClass().getSimpleName());finishSession("连接异常","请停止后再次尝试。");}
        finally {if(!ended)finishSession("连接已关闭","可以重新开始。");}
    }
    @Override public void onTimeout(int startId,int fgsType){finishSession("系统已暂停同步","请重新打开拍贴。");}
    @Override public void onDestroy(){
        if(!ended){title="同步已关闭";detail="可以随时重新开始。";terminate();}
        super.onDestroy();
    }
}
