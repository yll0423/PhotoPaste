using System;
using System.Text;
using System.Windows.Forms;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Threading;
using System.Runtime.InteropServices;
using System.Linq;
using System.Net;

internal class Validation {
    [DllImport("user32.dll",SetLastError=true,CharSet=CharSet.Unicode)] static extern IntPtr CreateWindowStation(string name,int flags,uint access,IntPtr security);
    [DllImport("user32.dll",SetLastError=true)] static extern bool SetProcessWindowStation(IntPtr station);
    [DllImport("user32.dll",SetLastError=true)] static extern IntPtr GetProcessWindowStation();
    [DllImport("user32.dll",SetLastError=true,CharSet=CharSet.Unicode)] static extern IntPtr CreateDesktop(string name,string device,IntPtr mode,int flags,uint access,IntPtr sec);
    [DllImport("user32.dll",SetLastError=true)] static extern bool SetThreadDesktop(IntPtr desk);
    internal static void Require(bool condition,string step){
        if(!condition)throw new Exception(step+" failed "+Marshal.GetLastWin32Error());
    }
    [DllImport("user32.dll",CharSet=CharSet.Unicode,SetLastError=true)] static extern bool GetUserObjectInformation(IntPtr h,int index,StringBuilder info,int len,out int needed);
    static string Name(IntPtr h){
        var name=new StringBuilder(400);
        Require(GetUserObjectInformation(h,2,name,800,out var n),"verify station name");
        return name.ToString();
    }
    static int Main(string[] args){
        try{
            IntPtr prior=GetProcessWindowStation();
            var station=CreateWindowStation(null,0,0x02000000,IntPtr.Zero);
            Require(station!=IntPtr.Zero,"isolated clipboard station creation");
            string initial=Name(prior),other=Name(station);
            Console.WriteLine("Distinct station names: "+!initial.Equals(other,StringComparison.OrdinalIgnoreCase));
            Require(!initial.Equals(other,StringComparison.OrdinalIgnoreCase)&&!other.Equals("WinSta0",StringComparison.OrdinalIgnoreCase),"noninteractive station");
            Require(SetProcessWindowStation(station)&&GetProcessWindowStation()==station&&station!=prior,"private station");
            var desk=CreateDesktop("Isolated",null,IntPtr.Zero,0,0x02000000,IntPtr.Zero);
            Require(desk!=IntPtr.Zero,"create private desktop");
            Require(SetThreadDesktop(desk),"select private desktop");
            int code=1;
            var t=new Thread(()=>{try{code=Run(args,station,desk);}catch(Exception ex){Console.Error.WriteLine(ex);}});
            t.SetApartmentState(ApartmentState.STA);t.Start();t.Join();return code;
        }catch(Exception e){Console.Error.WriteLine(e.ToString());return 1;}
    }
    static int Run(string[] args,IntPtr station,IntPtr desk){
        try{
            Require(GetProcessWindowStation()==station,"isolated window station");
            Console.WriteLine("PASS private station; normal clipboard untouched");
            Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);
            using(var home=new Home(new string[0],true)){
                home.Show();Application.DoEvents();
                if(args.Contains("--wireless"))home.Wireless();
                else{home.Verify();FileTests();}
                home.Close();
            }
            return 0;
        }catch(Exception e){Console.Error.WriteLine(e.ToString());return 1;}
    }
    class Duplex:Stream{
        internal readonly MemoryStream src=new MemoryStream(),sink=new MemoryStream();
        internal Duplex(params byte[][] payloads){foreach(var p in payloads)src.Write(p,0,p.Length);src.Position=0;}
        public override void Write(byte[] a,int p,int n)=>sink.Write(a,p,n);
        public override int Read(byte[] a,int p,int n)=>src.Read(a,p,Math.Min(n,991));
        public override void Flush(){}
        public override bool CanRead=>true;public override bool CanSeek=>false;public override bool CanWrite=>true;
        public override long Position{get=>src.Position;set=>throw new NotSupportedException();}
        public override long Length=>src.Length;
        public override long Seek(long n,SeekOrigin o)=>throw new NotSupportedException();
        public override void SetLength(long n)=>throw new NotSupportedException();
    }
    static byte[] Num(int x)=>BitConverter.GetBytes(IPAddress.HostToNetworkOrder(x));
    static void FileTests(){
        string path=Path.Combine("build","pp-test-"+Guid.NewGuid().ToString("N")+".bin");
        string title="拍贴示例.bin";
        byte[] name=Encoding.UTF8.GetBytes(title),head={0,(byte)name.Length},body=new byte[1048576+5];
        new Random(815).NextBytes(body);
        path=Path.GetFullPath(path);
        Require(!File.Exists(path),"fresh target");
        Func<string,int,string> choose=(s,n)=>s==title&&n==body.Length?path:null;
        try{
            var pipe=new Duplex(Num(body.Length),head,name,body);
            Require(Wire.Receive(pipe,7,null,choose)=='K'&&pipe.sink.ToArray()[0]=='Y'&&File.ReadAllBytes(path).SequenceEqual(body),"receive bytes");
            pipe=new Duplex(Num(body.Length),head,name,body);
            Require(Wire.Receive(pipe,7,null,choose)=='N'&&pipe.sink.ToArray()[0]=='N'&&File.ReadAllBytes(path).SequenceEqual(body),"no overwrite");
            using(var packet=new Outgoing(path)){
                pipe=new Duplex(new byte[]{(byte)'K'});
                Require(Wire.SendNext(pipe,packet),"reverse ack");
                pipe.sink.Position=0;Require(pipe.sink.ReadByte()==7&&Wire.Number(pipe.sink)==body.Length,"reverse header");
                int n=pipe.sink.ReadByte()*256+pipe.sink.ReadByte();
                Require(Wire.Utf8.GetString(Wire.ReadExact(pipe.sink,n))==Path.GetFileName(path)&&Wire.ReadExact(pipe.sink,body.Length).SequenceEqual(body),"reverse payload");
            }
            pipe=new Duplex(Num(body.Length),head,name,new byte[]{42});
            try{Wire.Receive(pipe,7,null,(s,n)=>path+".incomplete");throw new Exception("truncation not detected");}
            catch(EndOfStreamException){}
            Require(!File.Exists(path+".incomplete"),"fail closed on truncation");
            pipe=new Duplex(Num(0));Require(Wire.Receive(pipe,9,(t,a)=>(t==9&&a.Length==0?'K':'E'),null)=='K',"remote clear");
            pipe=new Duplex(Num(Wire.MaxImage+1));
            try{Wire.Receive(pipe,1,null,null);throw new Exception("oversized image accepted");}catch(InvalidDataException){}
            pipe=new Duplex(Num(0),head,name);
            Require(Wire.Receive(pipe,7,null,(s,n)=>null)=='N'&&pipe.sink.ToArray()[0]=='N',"cancel");
            Require(Wire.CleanName("../dir/\u202eCON.txt").IndexOf('/')==-1&&Wire.CleanName("CON")=="_CON","filename");
            Console.WriteLine("PASS bidirectional stream, size limits, filenames, duplicate, cancellation, interrupted transfer");
        }finally{if(File.Exists(path)&&File.ReadAllBytes(path).SequenceEqual(body))File.Delete(path);}
    }
}
sealed partial class Home {
    static byte[] Generated(int k,int width=1040,int height=640){
        using(var b=new Bitmap(width,height))
        using(var m=new MemoryStream()){
            using(var g=Graphics.FromImage(b)){
                g.Clear(Color.FromArgb(16,62,56));
                g.FillRectangle(Brushes.White,36,36,width-72,height-72);
                g.FillEllipse(Brushes.MediumSeaGreen,55,55,135,135);
                using(var font=new Font("Microsoft YaHei UI",48))g.DrawString("拍贴  "+k,font,Brushes.Teal,220,180);
                for(int r=0;r<3;r++)g.FillRectangle(Brushes.Silver,220,310+38*r,400-r*40,14);
            }
            b.Save(m,ImageFormat.Jpeg);return m.ToArray();
        }
    }
    void SaveLayout(string name){
        Application.DoEvents();Refresh();
        using(var img=new Bitmap(ClientSize.Width,ClientSize.Height)){
            using(var full=new Bitmap(Width,Height)){
                DrawToBitmap(full,new Rectangle(0,0,Width,Height));
                full.Save(Path.Combine("build",name+".png"),ImageFormat.Png);
            }
        }
    }
    internal void Verify(){
        SetStatus("等待手机开启","手机打开「拍贴」，点「开始同步」。",false);
        SaveLayout("window-empty");
        Validation.Require(Receive(Wire.Test,Generated(0),0)=='K'&&PhotoClipboard.VerifyTest(Handle),"test DIB/PNG");
        Validation.Require(PhotoClipboard.Recorded==PhotoClipboard.GetClipboardSequenceNumber(),"clipboard sequence");
        using(var p=PhotoClipboard.ReadForPhone(Handle))Validation.Require(p.Kind==5&&p.Data[1]==80,"reverse png");
        for(int i=1;i<=13;i++)Validation.Require(Receive(i%5+1,Generated(i),link.Epoch)=='K',"photo "+i);
        Validation.Require(photos.Count==10&&photos.Used<=Gallery.Capacity&&photos[0].Kind==4,"history");
        SaveLayout("window-full");
        CopyOld(3);
        Validation.Require(PhotoClipboard.Owns(Handle)&&PhotoClipboard.VerifyTest(Handle),"recopy");
        Validation.Require(ClearPhotos(false)&&photos.Count==0&&photos.Used==0&&!Clipboard.ContainsImage(),"clean");
        Validation.Require(Receive(Wire.Snap,Generated(1),link.Epoch)=='K',"photo again");
        Clipboard.SetText("来自其他软件");
        Validation.Require(ClearPhotos(false)&&Clipboard.GetText()=="来自其他软件","foreign text");
        using(var b=new Bitmap(130,120)){Clipboard.SetImage(b);}
        Validation.Require(ClearPhotos(false)&&Clipboard.ContainsImage(),"foreign image");
        byte[] message=Encoding.UTF8.GetBytes("传输测试\n中文与 English");
        Validation.Require(Receive(Wire.Text,message,link.Epoch)=='K'&&ClearPhotos(false),"phone text");
        using(var p=PhotoClipboard.ReadForPhone(Handle))Validation.Require(p.Kind==6&&p.Data.SequenceEqual(message),"text preservation");
        int old=link.Epoch;
        Validation.Require(Receive(Wire.Crop,Generated(4),old)=='K'&&Receive(Wire.Clear,new byte[0],old)=='K',"mobile clear");
        Validation.Require(Receive(Wire.Crop,Generated(4),old)=='N'&&photos.Count==0,"stale image refused");
        Console.WriteLine("PASS 13 deliveries, re-copy, max 10, PNG/DIB, own image removed, other app text/image and phone text preserved, stale packet, remote clear");
        for(int i=0;i<5;i++){
            var img=Generated(i);Array.Resize(ref img,6*1024*1024);
            photos.Add(new PhotoEntry(1,img));
        }
        Validation.Require(photos.Count==2&&photos.Used==12*1024*1024,"byte cap");
        ClearPhotos(false);Gallery.Reclaim();
        int epoch=link.Epoch;
        var t=System.Diagnostics.Stopwatch.StartNew();
        Validation.Require(Receive(1,Generated(2,3072,2304),epoch)=='K'&&photos[0].Size.Width==3072,"large image");
        Console.WriteLine("PASS 16 MiB bound and 3072px transfer, "+t.ElapsedMilliseconds+"ms");
        ClearPhotos(false);Gallery.Reclaim();Console.WriteLine("Managed memory after cleanup "+GC.GetTotalMemory(true));
    }
    internal void Wireless(){
        bool delivered=false;
        link.checkMode=true;
        link.Incoming=(k,data,epoch)=>(char)Invoke(new Func<char>(()=>{
            if(k!=Wire.Test)throw new InvalidDataException("not a setup card");
            char ack=Receive(k,data,epoch);delivered=ack=='K';return ack;
        }));
        link.Status=(a,b,c)=>Console.WriteLine("WLAN "+a);
        link.CheckTag=code=>false;
        link.ChooseFile=(name,n)=>null;
        link.Sent=(k,ok)=>{};
        link.Start();
        var start=DateTime.UtcNow;
        while(!delivered&&(DateTime.UtcNow-start).TotalSeconds<65){Application.DoEvents();Thread.Sleep(16);}
        Thread.Sleep(750);
        Validation.Require(delivered&&photos.Count==1&&PhotoClipboard.VerifyTest(Handle),"real hotspot");
        Validation.Require(ClearPhotos(false)&&photos.Count==0&&!Clipboard.ContainsImage(),"wireless clear");
        link.Quit();Console.WriteLine("PASS real handset via hotspot; checked PNG/DIB 1040x640 in private clipboard, cleared");
    }
}
