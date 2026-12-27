using System;
using System.IO;
using System.Linq;
using System.Net;
using System.Text;
using System.Text.RegularExpressions;

internal sealed class Outgoing : IDisposable {
    internal readonly int Kind,Length;
    internal readonly byte[] Data;
    internal readonly FileStream File;
    internal readonly string Name;
    internal Outgoing(int kind,byte[] data){
        if((kind!=Wire.Pick&&kind!=Wire.Text)||data==null||data.Length==0||
             data.Length>(kind==Wire.Pick?Wire.MaxImage:380000))throw new InvalidDataException();
        Kind=kind;Data=data;Length=data.Length;
    }
    internal Outgoing(string path){
        Kind=Wire.FileType;Name=Wire.CleanName(Path.GetFileName(path));
        var stream=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.Read,65536,FileOptions.SequentialScan);
        try{
            if(stream.Length>Wire.MaxFile)throw new InvalidDataException("文件上限为 100 MB。");
            Length=(int)stream.Length;File=stream;
        }catch{stream.Dispose();throw;}
    }
    public void Dispose(){File?.Dispose();}
}

internal static class Wire {
    internal const int Photo=1,Screen=2,Snap=3,Crop=4,Pick=5,Text=6,FileType=7,Test=8,Clear=9;
    internal const int MaxImage=16*1024*1024,MaxText=1024*1024,MaxFile=100*1024*1024;
    internal static readonly UTF8Encoding Utf8=new UTF8Encoding(false,true);
    internal static string Label(int kind){
        switch(kind){
            case Photo:return "相机";
            case Screen:return "截图";
            case Snap:return "快拍";
            case Crop:return "框选";
            case Pick:return "相册";
            case Test:return "测试";
            case Text:return "文字";
            case FileType:return "文件";
            default:return "图片";
        }
    }
    internal static string CleanName(string name){
        name=new string((name??"").Select(x=>Path.GetInvalidFileNameChars().Contains(x)||char.IsControl(x)||
            (x>=0x202a&&x<=0x202e)||(x>=0x2066&&x<=0x2069)?'_':x).ToArray()).Trim(' ','.');
        if(name.Length>120)name=name.Substring(name.Length-120).Trim(' ','.');
        if(string.IsNullOrWhiteSpace(name))return "拍贴文件";
        if(Regex.IsMatch(name,@"^(?:CON|AUX|PRN|NUL|COM[0-9]|LPT[0-9])(?:\.|$)",RegexOptions.IgnoreCase))name="_"+name;
        return name;
    }
    internal static byte[] ReadExact(Stream s,int size){
        if(size<0||size>MaxImage)throw new InvalidDataException();
        byte[] buf=new byte[size];int at=0;
        while(at<size){int n=s.Read(buf,at,size-at);if(n<=0)throw new EndOfStreamException();at+=n;}
        return buf;
    }
    internal static int Number(Stream s)=>IPAddress.NetworkToHostOrder(BitConverter.ToInt32(ReadExact(s,4),0));
    internal static void Code(Stream s,char code){s.WriteByte((byte)code);s.Flush();}
    internal static void Pipe(Stream src,Stream dest,int size){
        byte[] buf=new byte[65536];
        while(size>0){
            int n=src.Read(buf,0,Math.Min(buf.Length,size));if(n<=0)throw new EndOfStreamException();
            dest.Write(buf,0,n);size-=n;
        }
    }
    internal static char Receive(Stream s,int kind,Func<int,byte[],char> data,Func<string,int,string> choose){
        if(kind==0)return 'K';
        int n=Number(s);
        if(n<0||n>MaxFile)throw new InvalidDataException();
        if(kind==FileType){
            byte[] head=ReadExact(s,2);
            int count=head[0]*256+head[1];if(count<1||count>600)throw new InvalidDataException();
            string filename=CleanName(Utf8.GetString(ReadExact(s,count)));
            string path=choose(filename,n);
            if(string.IsNullOrEmpty(path)||!Path.IsPathRooted(path)||File.Exists(path)||Directory.Exists(path)){
                Code(s,'N');return 'N';
            }
            string temp=Path.Combine(Path.GetDirectoryName(Path.GetFullPath(path)),".ppt-"+Guid.NewGuid().ToString("N")+".part");
            bool created=false,started=false;
            try{
                using(var file=new FileStream(temp,FileMode.CreateNew,FileAccess.Write,FileShare.None,65536,FileOptions.SequentialScan)){
                    created=true;started=true;Code(s,'Y');Pipe(s,file,n);file.Flush(true);
                }
                File.Move(temp,path);created=false;
                return 'K';
            }catch(Exception e)when(!started&&(e is IOException||e is UnauthorizedAccessException||e is NotSupportedException)){
                Code(s,'N');return 'E';
            }finally{if(created){try{File.Delete(temp);}catch{}}}
        }
        bool photo=(kind>=Photo&&kind<=Pick)||kind==Test;
        if(photo?(n<100||n>MaxImage):(kind==Text?(n<1||n>MaxText):kind!=Clear||n!=0))throw new InvalidDataException();
        return data(kind,ReadExact(s,n));
    }
    internal static bool SendNext(Stream s,Outgoing packet){
        if(packet==null){s.WriteByte(0);s.Flush();return true;}
        s.WriteByte((byte)packet.Kind);
        var header=BitConverter.GetBytes(IPAddress.HostToNetworkOrder(packet.Length));
        s.Write(header,0,4);
        if(packet.Kind==FileType){
            byte[] name=Encoding.UTF8.GetBytes(packet.Name);
            if(name.Length>600)throw new InvalidDataException();
            s.WriteByte((byte)(name.Length>>8));s.WriteByte((byte)name.Length);s.Write(name,0,name.Length);
            Pipe(packet.File,s,packet.Length);
        }else s.Write(packet.Data,0,packet.Length);
        s.Flush();int answer=s.ReadByte();
        if(answer!='K'&&answer!='E')throw new EndOfStreamException();return answer=='K';
    }
}
