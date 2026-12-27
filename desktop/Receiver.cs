using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Threading;

internal sealed class Receiver
{
    internal const int Port=47561, Live=1, Test=2, Enroll=4;
    internal const string DeviceFile="paired.bin";
    internal static readonly string DefaultRoot=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"PhotoPaste","Data");
    internal static string PathHere(string name)=>Path.Combine(DefaultRoot,name);
    readonly string root;
    string State(string name)=>Path.Combine(root,name);
    public string DeviceTag=>Tag(paired);
    public static string Tag(byte[] id)=>id==null?"未配对":BitConverter.ToString(id,0,2).Replace("-","")+" "+BitConverter.ToString(id,2,2).Replace("-","");
    public volatile bool Paused,Closing;
    public volatile int Epoch;
    public volatile bool Ready;
    public Func<int,byte[],int,char> Incoming;
    public Func<string,int,string> ChooseFile;
    public Action<int,bool> Sent;
    Outgoing pending;
    readonly object gate=new object();
    public bool Queue(Outgoing request){
        lock(gate){
            if(!Ready||Paused||Closing||pending!=null){request.Dispose();return false;}
            pending=request;return true;
        }
    }
    Outgoing Take(){
        lock(gate){var send=pending;pending=null;return send;}
    }
    void ResetQueue(){
        lock(gate){Ready=false;pending?.Dispose();pending=null;}
    }
    public void Cleared(){
        Interlocked.Increment(ref Epoch);
        lock(gate){if(pending?.Kind==Wire.Pick){pending.Dispose();pending=null;}}
    }
    public Action<string,string,bool> Status;
    public Func<string,bool> CheckTag;
    volatile bool online;
    long collectedAt;
    // On idle heartbeats, drop the large decoded staging buffers, not the OS-owned clipboard.
    void ReclaimIdle(){
        if(collectedAt==0 || (DateTime.UtcNow.Ticks-collectedAt)<TimeSpan.TicksPerSecond*3)return;
        collectedAt=0;
        if(GC.GetTotalMemory(false)<1024*1024*9)return;
        System.Runtime.GCSettings.LargeObjectHeapCompactionMode=System.Runtime.GCLargeObjectHeapCompactionMode.CompactOnce;
        GC.Collect(GC.MaxGeneration,GCCollectionMode.Forced,true,true);
    }
    readonly AutoResetEvent trigger=new AutoResetEvent(false);
    volatile TcpClient current;
    volatile byte[] paired;
    X509Certificate2 cert;
    readonly object stateLock=new object();
    string last="";
    public void Note(string line){
        try{lock(stateLock){
            if(line==last&&!line.StartsWith("PHOTO_OK"))return;last=line;
            File.WriteAllText(State("status.txt"),DateTime.Now.ToString("s")+" "+line+Environment.NewLine);
        }}catch{}
    }
    public Receiver(string directory=null){
        root=directory??DefaultRoot;
        Directory.CreateDirectory(root);
        if(File.Exists(State(DeviceFile))){
            paired=File.ReadAllBytes(State(DeviceFile));
            if(paired.Length!=32)throw new InvalidDataException("Invalid pairing");
        }
    }
    public static Tuple<IPAddress,IPAddress> Hotspot(){
        foreach(var nic in NetworkInterface.GetAllNetworkInterfaces()){
            if(nic.NetworkInterfaceType!=NetworkInterfaceType.Wireless80211||nic.OperationalStatus!=OperationalStatus.Up)continue;
            var props=nic.GetIPProperties();
            foreach(var gw in props.GatewayAddresses){
                var ip=gw.Address;
                if(ip.AddressFamily!=AddressFamily.InterNetwork)continue;
                byte[] a=ip.GetAddressBytes();
                if(!(a[0]==10||(a[0]==172&&a[1]>=16&&a[1]<=31)||(a[0]==192&&a[1]==168)))continue;
                foreach(var addr in props.UnicastAddresses){
                    if(addr.Address.AddressFamily!=AddressFamily.InterNetwork)continue;
                    var b=addr.Address.GetAddressBytes();
                    if(a[0]==b[0]&&a[1]==b[1]&&a[2]==b[2]&&!ip.Equals(addr.Address))return Tuple.Create(addr.Address,ip);
                }
            }
        }
        return null;
    }
    public void Start(){
        new Thread(Run){IsBackground=true,Name="PhotoPaste Receiver"}.Start();
    }
    public void Interrupt(bool stop){
        Paused=stop;ResetQueue();
        try{current?.Close();}catch{}
        trigger.Set();
    }
    public void Quit(){
        Closing=true;Interrupt(true);
    }
    static void SaveNew(string path,byte[] bytes){
        string temp=path+"."+Guid.NewGuid().ToString("N")+".tmp";
        try{
            using(var output=new FileStream(temp,FileMode.CreateNew,FileAccess.Write,FileShare.None)){
                output.Write(bytes,0,bytes.Length);output.Flush(true);
            }
            File.Move(temp,path);
        }finally{if(File.Exists(temp))File.Delete(temp);}
    }
    internal void LoadCertificate(){
        string path=State("receiver.bin");
        if(cert!=null)return;
        if(!File.Exists(path)){
            if(paired!=null)throw new InvalidDataException("Missing PC identity");
            using(var rsa=new RSACng(3072)){
                var request=new CertificateRequest("CN=PhotoPaste.local",rsa,HashAlgorithmName.SHA256,RSASignaturePadding.Pkcs1);
                request.CertificateExtensions.Add(new X509BasicConstraintsExtension(false,false,0,true));
                request.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature|X509KeyUsageFlags.KeyEncipherment,true));
                request.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension(new OidCollection{new Oid("1.3.6.1.5.5.7.3.1")},false));
                using(var identity=request.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1),DateTimeOffset.UtcNow.AddYears(10))){
                    var key=identity.Export(X509ContentType.Pfx,"");
                    try{SaveNew(path,ProtectedData.Protect(key,null,DataProtectionScope.CurrentUser));}
                    finally{Array.Clear(key,0,key.Length);}
                }
            }
        }
        var pfx=ProtectedData.Unprotect(File.ReadAllBytes(path),null,DataProtectionScope.CurrentUser);
        try{cert=new X509Certificate2(pfx,"",X509KeyStorageFlags.UserKeySet);}
        finally{Array.Clear(pfx,0,pfx.Length);}
        if(!cert.HasPrivateKey)throw new CryptographicException();
    }
    static byte[] ReadExact(Stream s,int n){
        byte[] data=new byte[n];int at=0;
        while(at<n){int num=s.Read(data,at,n-at);if(num<1)throw new EndOfStreamException();at+=num;}
        return data;
    }
    static int ReadNum(Stream s){byte[] b=ReadExact(s,4);return IPAddress.NetworkToHostOrder(BitConverter.ToInt32(b,0));}
    static void Send(Stream s,char code){s.WriteByte((byte)code);s.Flush();}
    internal void Forget(){
        Interrupt(true);
        lock(stateLock){
            File.Delete(State(DeviceFile));paired=null;
        }
        Interrupt(false);
    }
    void ConfirmPair(SslStream ssl,byte[] verifier){
        if(paired!=null||Paused||Closing){Send(ssl,'N');return;}
        Send(ssl,'P');
        using(var sha=SHA256.Create()){
            var digest=sha.ComputeHash(sha.ComputeHash(cert.RawData).Concat(verifier).ToArray());
            var hex=BitConverter.ToString(digest,0,8).Replace("-","");
            var code=String.Join(" ",Enumerable.Range(0,4).Select(i=>hex.Substring(i*4,4)));
            var elapsed=System.Diagnostics.Stopwatch.StartNew();
            bool approved=CheckTag(code);
            if(elapsed.Elapsed.TotalSeconds>110||Paused||Closing)return;
            ssl.ReadTimeout=Math.Max(1000,110000-(int)elapsed.ElapsedMilliseconds);
            if(ssl.ReadByte()!='Y'||!approved){Send(ssl,'N');return;}
            Send(ssl,'Y');
            if(!sha.ComputeHash(ReadExact(ssl,32)).SequenceEqual(verifier)){
                Send(ssl,'N');return;
            }
            lock(stateLock){
                if(Paused||Closing||paired!=null)return;
                SaveNew(State(DeviceFile),verifier);paired=verifier;
            }
            Send(ssl,'K');Note("PAIRED");trigger.Set();
        }
    }
    internal void Connect(IPAddress ip,IPAddress origin,int port){
        using(var tcp=new TcpClient(AddressFamily.InterNetwork)){
            current=tcp;
            if(Paused||Closing)return;
            tcp.Client.Bind(new IPEndPoint(origin,0));tcp.NoDelay=true;
            var ar=tcp.BeginConnect(ip,port,null,null);
            using(var handle=ar.AsyncWaitHandle)if(!handle.WaitOne(1400))throw new TimeoutException();
            tcp.EndConnect(ar);
            tcp.ReceiveTimeout=30000;tcp.SendTimeout=20000;
            using(var ssl=new SslStream(tcp.GetStream(),false)){
                ssl.AuthenticateAsServer(cert,false,SslProtocols.Tls12,false);
                if(!ssl.IsEncrypted||!ssl.IsAuthenticated||ReadNum(ssl)!=0x50503035)throw new InvalidDataException("unexpected peer");
                int mode=ssl.ReadByte();
                if(mode==Enroll){ConfirmPair(ssl,ReadExact(ssl,32));return;}
                if(mode!=Live&&mode!=Test)throw new InvalidDataException("mode");
                byte[] hash;
                using(var sha=SHA256.Create())hash=sha.ComputeHash(ReadExact(ssl,32));
                var expected=paired;
                if(expected==null||!expected.SequenceEqual(hash)){
                    Send(ssl,'N');Note("PAIR_MISMATCH");
                    Status("设备码不匹配","换设备请在两端解除配对后再试。",false);
                    return;
                }
                if(Paused||Closing)return;
                Send(ssl,'Y');
                online=true;Ready=mode==Live;
                Note("CONNECTED "+(Ready?"LIVE":"TEST")+" WLAN");
                Status(Ready?"已连接，可以拍照":"正在测试热点",Ready?"新照片会自动复制，按 Ctrl + V 粘贴。":"正在接收手机生成的测试图。",Ready);
                while(!Closing&&!Paused){
                    int kind=ssl.ReadByte();
                    if(kind<0)throw new EndOfStreamException();
                    if((mode!=Live&&kind!=Wire.Test)||(mode==Live&&kind==Wire.Test))throw new InvalidDataException("wrong frame");
                    int epoch=Epoch;
                    char ack=Wire.Receive(ssl,kind,(k,data)=>Incoming(k,data,epoch),ChooseFile);
                    if(Closing||Paused)return;
                    if(mode!=Live){
                        Note(ack=='K'?"TEST_PASS WLAN PNG DIB 1040x640":"TEST_VERIFY_FAILED");
                        Send(ssl,ack);collectedAt=DateTime.UtcNow.Ticks;return;
                    }
                    if(kind!=0){
                        collectedAt=DateTime.UtcNow.Ticks;
                        if(kind==Wire.FileType)Status(ack=='K'?"文件已保存":ack=='N'?"已取消接收":"保存失败",ack=='K'?"已保存到你选的位置。":"没有覆盖已有文件。",true);
                        Note(ack=='K'?(kind==Wire.Clear?"CLEAR_OK":kind==Wire.Text?"TEXT_OK":kind==Wire.FileType?"FILE_OK":"PHOTO_OK WLAN "+kind):
                            (ack=='N'?"CANCELED ":"NOT_DELIVERED ")+kind);
                    }
                    ssl.WriteByte((byte)ack);
                    using(var packet=Take()){
                        bool ok=Wire.SendNext(ssl,packet);
                        if(packet!=null){
                            Note((ok?"SENT_OK ":"SENT_FAIL ")+packet.Kind);
                            Sent(packet.Kind,ok);collectedAt=DateTime.UtcNow.Ticks;
                        }
                    }
                    ReclaimIdle();
                }
            }
        }
    }
    void Run(){
        try{LoadCertificate();}catch(Exception ex){
            Note("CERT_ERROR "+ex.GetType().Name);
            Status("配对文件不可用","请检查本机账户与配对文件，查看使用说明。",false);return;
        }
        int retry=0;bool report=true;
        try{
            while(!Closing){
                ReclaimIdle();
                if(Paused){trigger.WaitOne(2000);report=true;continue;}
                try{
                    var hp=Hotspot();
                    if(hp==null){
                        Status("等待手机热点","在电脑的 Wi-Fi 列表中连接手机热点。",false);
                        trigger.WaitOne(3000);report=true;continue;
                    }
                    if(report){
                        Status("等待手机开启","手机打开「拍贴」，点「开始同步」。",false);
                        report=false;
                    }
                    Connect(hp.Item2,hp.Item1,Port);
                    retry=0;
                }
                catch(Exception exc){
                    if(!Closing&&!Paused){
                        if(online){
                            Status("等待手机重连","重新开启手机同步即可，断开期间不会补传。",false);
                            retry=0;Note("DISCONNECTED");
                        }
                        if((online==false&&!(exc is SocketException)&&!(exc is TimeoutException)&&!(exc is EndOfStreamException))){
                            Note("LINK_ERROR WLAN "+exc.GetType().Name+" "+exc.InnerException?.GetType().Name+" "+exc.HResult);
                        }
                    }
                }finally{ResetQueue();current=null;online=false;}
                if(Closing)break;
                if(trigger.WaitOne(retry<12?1450:3100)){retry=0;report=true;}
                else if(retry<1000)retry++;
            }
        }finally{cert.Dispose();}
    }
}
