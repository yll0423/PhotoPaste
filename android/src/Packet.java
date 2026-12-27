package io.github.yll0423.photopaste;
import android.content.*;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.net.Socket;
import java.util.Locale;

final class Packet {
    static final int PHOTO=1, SCREEN=2, SNAP=3, CROP=4, PICK=5, TEXT=6, FILE=7, TEST=8, CLEAR=9;
    static final int MAX_IMAGE=16*1024*1024,MAX_TEXT=1024*1024,MAX_FILE=100*1024*1024;
    final int type,length; final byte[] data; final Uri document; final String name;
    Packet(int kind,byte[] bytes){type=kind;data=bytes;length=bytes.length;document=null;name="";}
    Packet(Uri uri,int size,String title){type=FILE;name=title;document=uri;length=size;data=null;}
    static String clean(String text){
        if(text==null)text="file";
        text=text.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069]","_").trim();
        while(text.startsWith("."))text=text.substring(1);
        if(text.length()>120)text=text.substring(text.length()-120);
        if(text.trim().isEmpty())text="file";
        return text;
    }
    static Packet document(Context c,Uri u)throws Exception {
        if(!"content".equals(u.getScheme()))throw new IOException();
        try(Cursor p=c.getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(p==null||!p.moveToFirst()||p.isNull(1))throw new IOException();
            long n=p.getLong(1);if(n<0||n>MAX_FILE)throw new IOException();
            return new Packet(u,(int)n,clean(p.getString(0)));
        }
    }
    static void pipe(InputStream in,OutputStream out,int size)throws Exception{
        byte[] buf=new byte[65536];
        while(size>0){int n=in.read(buf,0,Math.min(buf.length,size));if(n<=0)throw new EOFException();
            out.write(buf,0,n);size-=n;}
    }
    static int send(Packet p,Socket socket,DataInputStream in,DataOutputStream out,Context ctx) throws Exception{
        if(p==null){out.writeByte(0);out.flush();}
        else{
            if(p.type!=FILE&&p.length>MAX_IMAGE)throw new IOException("size");
            out.writeByte(p.type);out.writeInt(p.length);
            if(p.type==FILE){
                byte[] filename=p.name.getBytes(StandardCharsets.UTF_8);
                out.writeShort(filename.length);out.write(filename);out.flush();
                int ok;
                try{socket.setSoTimeout(125000);ok=in.read();}finally{socket.setSoTimeout(30000);}
                if(ok!='Y'&&ok!='N')throw new EOFException();
                if(ok=='Y'){
                    try(InputStream input=ctx.getContentResolver().openInputStream(p.document)){
                        if(input==null)throw new IOException();pipe(input,out,p.length);
                    }
                }
            }else out.write(p.data);
            out.flush();
        }
        int ack=in.read();
        if(ack!='K'&&ack!='E'&&ack!='N')throw new EOFException();
        return ack;
    }
    static boolean accept(int type,DataInputStream in,Context c,Transport.Events events)throws Exception{
        int length=in.readInt();
        if(length<0||length>MAX_FILE)throw new IOException("bad length");
        if(type==FILE){
            int n=in.readUnsignedShort();if(n==0||n>600)throw new IOException();
            byte[] raw=new byte[n];in.readFully(raw);String name=clean(new String(raw,StandardCharsets.UTF_8));
            String suffix=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
            String mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(suffix);
            ContentValues entry=new ContentValues();
            entry.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
            entry.put(MediaStore.MediaColumns.MIME_TYPE,mime==null?"application/octet-stream":mime);
            entry.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/拍贴/");
            entry.put(MediaStore.MediaColumns.IS_PENDING,1);
            ContentResolver cr=c.getContentResolver();
            Uri target=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,entry);
            if(target==null)throw new IOException();
            boolean saved=false;
            try {
                try(OutputStream dst=cr.openOutputStream(target,"w")){
                    if(dst==null)throw new IOException();
                    pipe(in,dst,length);
                }
                entry.clear();entry.put(MediaStore.MediaColumns.IS_PENDING,0);
                if(cr.update(target,entry,null,null)!=1)throw new IOException();saved=true;
                events.received(FILE,"文件已存到 下载 / 拍贴");return true;
            }finally {if(!saved)cr.delete(target,null,null);}
        }
        if((type!=TEXT&&type!=PICK)||length<1||length>(type==TEXT?MAX_TEXT:MAX_IMAGE))throw new IOException("type");
        byte[] data=new byte[length];in.readFully(data);
        try{
            ClipData clip;
            if(type==TEXT){
                if(length>380000)return false;
                clip=ClipData.newPlainText("拍贴",new String(data,StandardCharsets.UTF_8));
            }else{
                BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(data,0,data.length,opt);
                if(opt.outWidth<=0||opt.outHeight<=0||opt.outWidth>3072||opt.outHeight>3072||!"image/png".equals(opt.outMimeType))return false;
                Uri uri=MemoryImage.stage(data);
                clip=ClipData.newUri(c.getContentResolver(),"拍贴",uri);
            }
            if(Build.VERSION.SDK_INT>=33){
                PersistableBundle b=new PersistableBundle();
                b.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true);clip.getDescription().setExtras(b);
            }
            c.getSystemService(ClipboardManager.class).setPrimaryClip(clip);
            if(type==TEXT)MemoryImage.release();
            events.received(type,type==TEXT?"文字已复制到手机":"图片已复制到手机，可在支持图片的应用粘贴");return true;
        }catch(RuntimeException error){return false;}
    }
}
