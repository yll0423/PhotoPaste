package io.github.yll0423.photopaste;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.UUID;

/** Single temporary item for Android's clipboard. No file-system image and no exported gallery. */
public final class MemoryImage extends ContentProvider {
    private static Uri id;
    private static byte[] image;
    public boolean onCreate(){return true;}
    static synchronized Uri stage(byte[] png){
        image=png;
        id=Uri.parse("content://io.github.yll0423.photopaste.paste/"+UUID.randomUUID()+"/image.png");
        final Uri item=id;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->expire(item),15L*60L*1000L);
        return id;
    }
    private static synchronized void expire(Uri item){if(item.equals(id))release();}
    static synchronized void release(){image=null;id=null;}
    static synchronized byte[] read(Uri uri){return uri!=null&&uri.equals(id)?image:null;}
    @Override public String getType(Uri uri){return read(uri)==null?null:"image/png";}
    @Override public Cursor query(Uri uri,String[] cols,String selection,String[] args,String order){
        byte[] data=read(uri); if(data==null)return null;
        if(cols==null)cols=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor matrix=new MatrixCursor(cols);Object[] row=new Object[cols.length];
        for(int k=0;k<cols.length;k++){
            if(OpenableColumns.DISPLAY_NAME.equals(cols[k]))row[k]="拍贴.png";
            if(OpenableColumns.SIZE.equals(cols[k]))row[k]=data.length;
        }
        matrix.addRow(row);return matrix;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        byte[] bytes=read(uri);
        if(!"r".equals(mode)||bytes==null)throw new FileNotFoundException();
        return openPipeHelper(uri,"image/png",null,bytes,(fd,u,m,o,b)->{
            try(OutputStream dest=new ParcelFileDescriptor.AutoCloseOutputStream(fd)){dest.write(b);}
            catch(IOException ignore){}
        });
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
