using System;
using System.IO;
using System.Net;
using System.Diagnostics;
using System.Security.Authentication;

internal class PairCheck {
    static void Require(bool ok){if(!ok)throw new Exception("Unexpected pairing result");}
    static int Main(string[] args){
        var info=new ProcessStartInfo(args[0],"-cp build/peer io.github.yll0423.photopaste.PhonePeer"){
            UseShellExecute=false,RedirectStandardOutput=true,CreateNoWindow=true
        };
        string folder=Path.GetFullPath("build/test-"+Guid.NewGuid().ToString("N"));
        using(var java=Process.Start(info)){
            try{
                int port=int.Parse(java.StandardOutput.ReadLine());
                string code=null;bool accepted=false;
                for(int i=0;i<8;i++){
                    var receiver=new Receiver(i==6?folder+"-other":folder);
                    receiver.LoadCertificate();
                    receiver.CheckTag=c=>{Require(i<3);code=c;return i!=1;};
                    receiver.Status=(a,b,c)=>{};
                    receiver.Incoming=(k,bytes,epoch)=>{
                        Require(i==3&&k==Wire.Test&&bytes.Length==128);
                        accepted=true;return 'K';
                    };
                    if(i==7)receiver.Forget();
                    try{receiver.Connect(IPAddress.Loopback,IPAddress.Loopback,port);Require(i!=6);}
                    catch(Exception e)when(i==6&&(e is IOException||e is AuthenticationException)){}
                    if(i==2)Require(code!=null&&code==java.StandardOutput.ReadLine());
                    Require(File.Exists(Path.Combine(folder,Receiver.DeviceFile))==(i>=2&&i<7));
                    receiver.Quit();
                }
                Require(java.WaitForExit(12000)&&java.ExitCode==0&&java.StandardOutput.ReadLine()=="PASS"&&accepted);
                Console.WriteLine("PASS Java / Windows TLS: either side can decline, matching codes, reload, frame, reject replacement phone, wrong secret, unknown PC, unpair");
                return 0;
            }catch(Exception err){Console.Error.WriteLine(err);return 1;}
            finally{
                if(!java.HasExited)java.Kill();
                foreach(var dir in new[]{folder,folder+"-other"}){
                    foreach(string name in new[]{"receiver.bin","paired.bin","status.txt"}){
                        string path=Path.Combine(dir,name);if(File.Exists(path))File.Delete(path);
                    }
                    if(Directory.Exists(dir))Directory.Delete(dir,false);
                }
            }
        }
    }
}
