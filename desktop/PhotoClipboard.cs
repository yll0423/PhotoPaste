using System;
using System.Runtime.InteropServices;
using System.Threading;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Text;
using System.Windows.Forms;
using System.Drawing.Drawing2D;

internal static class PhotoClipboard
{
    [DllImport("user32.dll", SetLastError=true)] static extern bool OpenClipboard(IntPtr owner);
    [DllImport("user32.dll")] static extern bool CloseClipboard();
    [DllImport("user32.dll")] static extern IntPtr GetClipboardOwner();
    [DllImport("user32.dll")] static extern bool EmptyClipboard();
    [DllImport("user32.dll")] static extern IntPtr SetClipboardData(uint format, IntPtr memory);
    [DllImport("user32.dll")] static extern IntPtr GetClipboardData(uint format);
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] static extern uint RegisterClipboardFormat(string name);
    [DllImport("kernel32.dll")] static extern IntPtr GlobalAlloc(uint flags,UIntPtr bytes);
    [DllImport("kernel32.dll")] static extern IntPtr GlobalLock(IntPtr h);
    [DllImport("kernel32.dll")] static extern bool GlobalUnlock(IntPtr h);
    [DllImport("kernel32.dll")] static extern IntPtr GlobalFree(IntPtr h);
    [DllImport("kernel32.dll")] static extern UIntPtr GlobalSize(IntPtr h);
    [DllImport("user32.dll")] internal static extern uint GetClipboardSequenceNumber();
    [DllImport("user32.dll")] static extern bool IsClipboardFormatAvailable(uint format);
    const uint DIB=8;
    // Scoped to this app; a V1 image or a later copy by another app must never be cleared by guesswork.
    static readonly uint MARK=RegisterClipboardFormat("io.github.yll0423.photopaste.image.2");
    static readonly byte[] Signature=Encoding.ASCII.GetBytes("PhotoPaste-local-photo-2");
    internal static uint Recorded;
    static void Mark(){
        var h=Allocate(Signature);
        if(!Put(MARK,ref h)){GlobalFree(h);throw new IOException("clipboard marker unavailable");}
    }
    static bool CheckOpen(IntPtr hwnd){
        if(!IsClipboardFormatAvailable(MARK)||(!IsClipboardFormatAvailable(PNG)&&!IsClipboardFormatAvailable(DIB)))return false;
        var owner=GetClipboardOwner();
        if(owner!=IntPtr.Zero&&owner!=hwnd)return false;
        IntPtr handle=GetClipboardData(MARK);
        if(handle==IntPtr.Zero||GlobalSize(handle).ToUInt64()<(ulong)Signature.Length)return false;
        IntPtr p=GlobalLock(handle);
        if(p==IntPtr.Zero)return false;
        try{for(int i=0;i<Signature.Length;i++)if(Marshal.ReadByte(p,i)!=Signature[i])return false;return true;}
        finally{GlobalUnlock(handle);}
    }
    internal static bool Owns(IntPtr hwnd){
        if(!IsClipboardFormatAvailable(MARK)||!OpenClipboard(hwnd))return false;
        try{return CheckOpen(hwnd);}finally{CloseClipboard();}
    }
    internal enum Cleared { Unrelated, Removed, Busy }
    internal static Cleared ClearImage(IntPtr hwnd){
        for(int n=0;n<14;n++){
            if(OpenClipboard(hwnd)){
                try{
                    if(!CheckOpen(hwnd))return Cleared.Unrelated;
                    if(!EmptyClipboard())return Cleared.Busy;
                    Recorded=0;return Cleared.Removed;
                }finally{CloseClipboard();}
            }
            Thread.Sleep(35);
        }
        return Cleared.Busy;
    }
    internal static void Text(IntPtr hwnd,string text,Func<bool> proceed){
        if(string.IsNullOrEmpty(text)||text.IndexOf('\0')>=0)throw new InvalidDataException();
        IntPtr memory=Allocate(Encoding.Unicode.GetBytes(text+"\0"));
        try{
            for(int n=0;n<20;n++){
                if(!proceed())throw new OperationCanceledException();
                if(OpenClipboard(hwnd)){
                    try{
                        if(!proceed())throw new OperationCanceledException();
                        if(!EmptyClipboard())throw new IOException("clipboard in use");
                        Flag(OMIT);Flag(CLOUD);Flag(HISTORY);
                        if(!Put(13,ref memory))throw new IOException("clipboard unavailable");
                        Recorded=0;return;
                    }finally{CloseClipboard();}
                }
                Thread.Sleep(45);
            }
            throw new IOException("clipboard busy");
        }finally{if(memory!=IntPtr.Zero)GlobalFree(memory);}
    }
    internal static byte[] Shrink(Image src){
        int w=src.Width,h=src.Height;
        if(w<=0||h<=0||(long)w*h>80000000)throw new InvalidDataException("图片尺寸过大。");
        double factor=Math.Min(1d,3072d/Math.Max(w,h));
        for(int pass=0;pass<4;pass++){
            int x=Math.Max(1,(int)Math.Round(w*factor)),y=Math.Max(1,(int)Math.Round(h*factor));
            using(var b=new Bitmap(x,y,PixelFormat.Format32bppArgb)){
                using(var g=Graphics.FromImage(b)){
                    g.CompositingMode=CompositingMode.SourceCopy;g.InterpolationMode=InterpolationMode.HighQualityBicubic;
                    g.DrawImage(src,new Rectangle(0,0,x,y),new Rectangle(0,0,w,h),GraphicsUnit.Pixel);
                }
                using(var m=new MemoryStream()){
                    b.Save(m,ImageFormat.Png);
                    if(m.Length<=Wire.MaxImage)return m.ToArray();
                }
            }
            factor*=0.78;
        }
        throw new InvalidDataException("图片过大，请先缩小。");
    }
    // Called only in response to an explicit user action on the PC.
    internal static Outgoing ReadForPhone(IntPtr hwnd){
        uint before=GetClipboardSequenceNumber();
        if(Clipboard.ContainsImage()||IsClipboardFormatAvailable(PNG)){
            byte[] data=null;
            if(OpenClipboard(hwnd)){
                try{
                    var handle=GetClipboardData(PNG);
                    if(handle!=IntPtr.Zero){
                        ulong length=GlobalSize(handle).ToUInt64();
                        if(length>24&&length<=48*1024*1024){
                            var p=GlobalLock(handle);
                            if(p!=IntPtr.Zero){
                                try{data=new byte[(int)length];Marshal.Copy(p,data,0,data.Length);}
                                finally{GlobalUnlock(handle);}
                            }
                        }
                    }
                }finally{CloseClipboard();}
            }
            if(data!=null){
                using(var stream=new MemoryStream(data,false))
                using(var img=Image.FromStream(stream,false,false))data=Shrink(img);
            }else{
                using(var img=Clipboard.GetImage()){
                    if(img==null)throw new InvalidDataException("无法获取图片，请换一张重试。");
                    data=Shrink(img);
                }
            }
            if(before!=GetClipboardSequenceNumber())throw new InvalidDataException("剪贴板已变化，请再试一次。");
            return new Outgoing(Wire.Pick,data);
        }
        if(Clipboard.ContainsText()){
            var bytes=Encoding.UTF8.GetBytes(Clipboard.GetText());
            if(bytes.Length<1||bytes.Length>380000)throw new InvalidDataException("文字太长，请分段发送。");
            if(before!=GetClipboardSequenceNumber())throw new InvalidDataException("剪贴板已变化，请再试一次。");
            return new Outgoing(Wire.Text,bytes);
        }
        throw new InvalidDataException("请先复制文字或图片，文件请点「发文件」。");
    }
    static readonly uint PNG=RegisterClipboardFormat("PNG");
    static readonly uint OMIT=RegisterClipboardFormat("ExcludeClipboardContentFromMonitorProcessing");
    static readonly uint HISTORY=RegisterClipboardFormat("CanIncludeInClipboardHistory");
    static readonly uint CLOUD=RegisterClipboardFormat("CanUploadToCloudClipboard");
    static IntPtr Allocate(byte[] data)
    {
        var h=GlobalAlloc(0x42,(UIntPtr)data.Length);
        if(h==IntPtr.Zero)throw new OutOfMemoryException();
        var p=GlobalLock(h);
        if(p==IntPtr.Zero){GlobalFree(h);throw new OutOfMemoryException();}
        try{Marshal.Copy(data,0,p,data.Length);}finally{GlobalUnlock(h);}
        return h;
    }
    static bool Put(uint fmt,ref IntPtr h)
    {
        if(fmt==0||h==IntPtr.Zero||SetClipboardData(fmt,h)==IntPtr.Zero)return false;
        h=IntPtr.Zero;return true;
    }
    static void Flag(uint format)
    {
        IntPtr ptr=Allocate(new byte[4]);
        if(!Put(format,ref ptr))GlobalFree(ptr);
    }
    static void WriteInt(byte[] a,int n,int val){Buffer.BlockCopy(BitConverter.GetBytes(val),0,a,n,4);}
    static byte[] CreateDib(Bitmap b)
    {
        int w=b.Width,h=b.Height,row=(w*3+3)&~3;
        byte[] data=new byte[40+row*h];
        WriteInt(data,0,40);WriteInt(data,4,w);WriteInt(data,8,h);
        data[12]=1;data[14]=24;
        WriteInt(data,20,row*h);WriteInt(data,24,3780);WriteInt(data,28,3780);
        var pixels=b.LockBits(new Rectangle(0,0,w,h),ImageLockMode.ReadOnly,PixelFormat.Format24bppRgb);
        try{for(int y=0;y<h;y++)Marshal.Copy(IntPtr.Add(pixels.Scan0,y*pixels.Stride),data,40+row*(h-y-1),w*3);}
        finally{b.UnlockBits(pixels);}
        return data;
    }
    public static Size Copy(IntPtr hwnd,byte[] jpeg,Func<bool> proceed)
    {
        if(jpeg.Length<100||jpeg[0]!=255||jpeg[1]!=216)throw new InvalidDataException();
        IntPtr dib=IntPtr.Zero,png=IntPtr.Zero;
        try{
            Size size;
            using(var stream=new MemoryStream(jpeg,false))
            using(var image=Image.FromStream(stream,false,false)){
                size=image.Size;
                if(size.Width>3072||size.Height>3072||image.RawFormat.Guid!=ImageFormat.Jpeg.Guid)throw new InvalidDataException();
                using(var rgb=new Bitmap(size.Width,size.Height,PixelFormat.Format24bppRgb)){
                    using(var g=Graphics.FromImage(rgb)){g.DrawImageUnscaled(image,0,0);}
                    dib=Allocate(CreateDib(rgb));
                    using(var mem=new MemoryStream()){
                        rgb.Save(mem,ImageFormat.Png);
                        png=Allocate(mem.ToArray());
                    }
                }
            }
            for(int n=0;n<36;n++){
                if(!proceed())throw new OperationCanceledException();
                if(OpenClipboard(hwnd)){
                    try{
                        if(!proceed())throw new OperationCanceledException();
                        if(!EmptyClipboard())throw new IOException("clipboard in use");
                        Flag(OMIT);Flag(CLOUD);Flag(HISTORY);
                        Mark();
                        bool a=Put(PNG,ref png),b=Put(DIB,ref dib);
                        if(!a&&!b)throw new IOException("clipboard unavailable");
                    }finally{CloseClipboard();}
                    Recorded=GetClipboardSequenceNumber();
                    return size;
                }
                Thread.Sleep(50);
            }
            throw new IOException("clipboard busy");
        }finally{if(dib!=IntPtr.Zero)GlobalFree(dib);if(png!=IntPtr.Zero)GlobalFree(png);}
    }
    public static bool VerifyTest(IntPtr hwnd)
    {
        // This runs only for the app's 1040 x 640 generated test card, never reads an old clipboard.
        if(!OpenClipboard(hwnd))return false;
        try{
            if(GetClipboardOwner()!=hwnd)return false;
            IntPtr hd=GetClipboardData(DIB),hp=GetClipboardData(PNG);
            if(hd==IntPtr.Zero||hp==IntPtr.Zero||GlobalSize(hd).ToUInt64()<1996840||GlobalSize(hp).ToUInt64()<24)return false;
            IntPtr d=GlobalLock(hd),p=GlobalLock(hp);
            try{
                if(d==IntPtr.Zero||p==IntPtr.Zero)return false;
                int corner=40+(639-11)*3120+11*3;
                return Marshal.ReadInt32(d,4)==1040&&Marshal.ReadInt32(d,8)==640&&
                       Marshal.ReadInt32(p)==unchecked((int)0x474e5089)&&
                       Math.Abs(Marshal.ReadByte(d,corner+2)-16)<12&&Math.Abs(Marshal.ReadByte(d,corner+1)-62)<12&&
                       Math.Abs(Marshal.ReadByte(d,corner)-56)<12&&GetClipboardData(CLOUD)!=IntPtr.Zero&&GetClipboardData(HISTORY)!=IntPtr.Zero;
            }finally{if(d!=IntPtr.Zero)GlobalUnlock(hd);if(p!=IntPtr.Zero)GlobalUnlock(hp);}
        }finally{CloseClipboard();}
    }
}
