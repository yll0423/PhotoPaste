package io.github.yll0423.photopaste;

import android.content.*;
import android.database.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;

final class NewPhotos implements AutoCloseable {
    static final Uri IMAGES=MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    final ContentResolver cr;
    final ArrayBlockingQueue<Boolean> changes=new ArrayBlockingQueue<>(1);
    final ContentObserver observer=new ContentObserver(null){
        @Override public void onChange(boolean self,Uri uri){changes.offer(true);}
    };
    final boolean camera,screens;
    final String clause;
    final long started;
    final long generation;
    long last;
    long marker=-1, markerSize, markerTime, listSince;
    String current;
    int failures;
    volatile boolean closed;
    NewPhotos(Context ctx,boolean takeCamera,boolean takeScreens) {
        camera=takeCamera;screens=takeScreens;cr=ctx.getContentResolver();
        String locations=(camera?"'DCIM/Camera/'":"")+(screens?(camera?",":"")+"'DCIM/Screenshots/','Pictures/Screenshots/'":"");
        clause="generation_added > ? AND relative_path IN ("+locations+") AND is_pending=0 AND is_trashed=0 AND _size>0 AND date_added>=? AND _id>?";
        started=System.currentTimeMillis();
        generation=MediaStore.getGeneration(ctx,MediaStore.VOLUME_EXTERNAL_PRIMARY);
        // Establish the boundary without opening any existing image.
        cr.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,true,observer);
        changes.offer(true);
    }
    @Override public void close(){
        closed=true;changes.offer(true);try{cr.unregisterContentObserver(observer);}catch(Exception ignored){}
    }
    static Bitmap decode(ImageDecoder.Source source)throws Exception{
        Bitmap b=ImageDecoder.decodeBitmap(source,(dec,info,src)->{
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            int max=Math.max(w,h);
            // Decode HEIC, orientation, colour and Ultra HDR on Android, omit location/EXIF.
            if(max>3072)dec.setTargetSize(Math.max(1,(int)((long)w*3072/max)),Math.max(1,(int)((long)h*3072/max)));
            dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            dec.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
        });
        if(Build.VERSION.SDK_INT>=34 && b.hasGainmap())b.setGainmap(null);
        return b;
    }
    static byte[] encode(ImageDecoder.Source source)throws Exception{
        Bitmap b=decode(source);
        try{return jpeg(b);}finally{b.recycle();}
    }
    static byte[] jpeg(Bitmap b)throws IOException{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            if(!b.compress(Bitmap.CompressFormat.JPEG,94,bytes))throw new IOException();
            if(bytes.size()>16777216)throw new IOException();
            return bytes.toByteArray();
    }
    // Only rows inserted after this particular encrypted connection was established.
    // Scan a short, indexed set of new camera rows. The periodic check covers missed OEM events.
    Packet next()throws Exception{
        long deadline=SystemClock.elapsedRealtime()+950;
        while(!closed&&SystemClock.elapsedRealtime()<deadline){
            changes.poll(marker<0?1000:180,TimeUnit.MILLISECONDS);
            if(closed)return null;
            long time=SystemClock.elapsedRealtime();
            if(time-listSince<100)SystemClock.sleep(100-(time-listSince));
            listSince=SystemClock.elapsedRealtime();
            String[] args={Long.toString(generation),Long.toString(started/1000-1),Long.toString(last)};
            long newest=-1,size=0;
            try(Cursor c=cr.query(IMAGES,new String[]{"_id","_size","datetaken","mime_type","_display_name","relative_path"},clause,args,"_id ASC")){
                if(c==null)continue;
                while(c.moveToNext()){
                    long taken=c.getLong(2);String mime=c.getString(3),name=c.getString(4);
                    if(name==null||name.startsWith(".")||mime==null)continue;
                    if(taken>0&&taken<started-900)continue;
                    if(!Arrays.asList("image/jpeg","image/jpg","image/heic","image/heif","image/png","image/webp","image/avif").contains(mime))continue;
                    newest=c.getLong(0);size=c.getLong(1);current=c.getString(5);break;
                }
            }
            if(newest<0){marker=-1;continue;}
            if(marker!=newest||size!=markerSize){
                marker=newest;markerSize=size;markerTime=SystemClock.elapsedRealtime();failures=0;continue;
            }
            if(SystemClock.elapsedRealtime()-markerTime<430)continue;
            try{
                byte[] data=encode(ImageDecoder.createSource(cr,ContentUris.withAppendedId(IMAGES,marker)));
                last=marker;marker=-1;return new Packet("DCIM/Camera/".equalsIgnoreCase(current)?Packet.PHOTO:Packet.SCREEN,data);
            } catch(SecurityException e){throw e;}
            catch(Exception e){
                if(++failures>=5){last=marker;marker=-1;throw new IOException("Cannot decode new photo",e);}
                markerTime=SystemClock.elapsedRealtime();
            }
        }
        return null;
    }
    static Bitmap testArt(){
        Bitmap b=Bitmap.createBitmap(1040,640,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(b);c.drawColor(0xff103e38);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xffbdf391);
        c.drawRoundRect(68,68,164,164,28,28,p);
        p.setColor(0xff103e38);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(10);
        p.setStrokeCap(Paint.Cap.ROUND);c.drawLine(94,116,110,132,p);c.drawLine(110,132,139,100,p);
        p.setStyle(Paint.Style.FILL);p.setTextSize(30);p.setColor(0xffbdf391);p.setFakeBoldText(true);
        c.drawText("拍贴   /   PHOTO PASTE",190,128,p);
        p.setColor(Color.WHITE);p.setTextSize(76);c.drawText("照片已到电脑剪贴板",67,307,p);
        p.setTextSize(36);p.setFakeBoldText(false);p.setColor(0xffd1e9e0);
        c.drawText("出现这张图，说明热点传图和粘贴都成功了。",70,393,p);
        p.setStrokeWidth(2);p.setColor(0xff387068);c.drawLine(70,478,970,478,p);
        p.setColor(0xffbdf391);p.setTextSize(30);c.drawText("手机生成的测试图     ·     未使用相册照片",70,559,p);
        return b;
    }
    static byte[] testCard()throws Exception{
        Bitmap b=testArt();ByteArrayOutputStream tmp=new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG,100,tmp);b.recycle();
        return encode(ImageDecoder.createSource(ByteBuffer.wrap(tmp.toByteArray())));
    }
}
