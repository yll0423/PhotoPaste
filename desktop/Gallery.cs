using System;
using System.IO;
using System.Drawing;
using System.Drawing.Imaging;
using System.Drawing.Drawing2D;
using System.Collections.Generic;

internal sealed class PhotoEntry : IDisposable {
    internal byte[] Bytes {get;private set;}
    internal readonly Bitmap Thumb;
    internal readonly DateTime At;
    internal readonly int Kind;
    internal readonly Size Size;
    internal PhotoEntry(int kind,byte[] jpeg) {
        if(jpeg==null||jpeg.Length<100||jpeg.Length>Wire.MaxImage||jpeg[0]!=255||jpeg[1]!=216)
            throw new InvalidDataException();
        using(var stream=new MemoryStream(jpeg,false))
        using(var img=Image.FromStream(stream,false,false)){
            if(img.RawFormat.Guid!=ImageFormat.Jpeg.Guid||img.Width>3072||img.Height>3072)throw new InvalidDataException();
            Size=img.Size;
            float zoom=Math.Min(192f/img.Width,128f/img.Height);
            Thumb=new Bitmap(Math.Max(1,(int)(img.Width*zoom)),Math.Max(1,(int)(img.Height*zoom)),PixelFormat.Format24bppRgb);
            using(var g=Graphics.FromImage(Thumb)){
                g.InterpolationMode=InterpolationMode.HighQualityBilinear;
                g.DrawImage(img,new Rectangle(Point.Empty,Thumb.Size),new Rectangle(Point.Empty,img.Size),GraphicsUnit.Pixel);
            }
        }
        Bytes=jpeg;Kind=kind;At=DateTime.Now;
    }
    public void Dispose(){Thumb.Dispose();Bytes=null;}
}

internal sealed class Gallery : IDisposable {
    internal const int Limit=10,Capacity=16*1024*1024;
    readonly List<PhotoEntry> history=new List<PhotoEntry>();
    internal int Count=>history.Count;
    internal int Used{get;private set;}
    internal PhotoEntry this[int i]=>i>=0&&i<Count?history[i]:null;
    internal void Add(PhotoEntry photo){
        if(photo?.Bytes==null||photo.Bytes.Length>Capacity)throw new InvalidDataException();
        while(Count>0&&(Count>=Limit||Used+photo.Bytes.Length>Capacity))RemoveLast();
        history.Insert(0,photo);Used+=photo.Bytes.Length;
    }
    void RemoveLast(){var old=history[Count-1];history.RemoveAt(Count-1);Used-=old.Bytes.Length;old.Dispose();}
    internal void Clear(){while(Count>0)RemoveLast();}
    public void Dispose(){Clear();}
    internal static void Reclaim(){
        try{
            System.Runtime.GCSettings.LargeObjectHeapCompactionMode=System.Runtime.GCLargeObjectHeapCompactionMode.CompactOnce;
            GC.Collect(GC.MaxGeneration,GCCollectionMode.Forced,true,true);
        }catch{}
    }
}
