package io.github.yll0423.photopaste;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Base64;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import javax.net.ssl.*;

final class Transport {
    static final int PORT = 47561;
    static final int LIVE = 1, TEST = 2;
    volatile ServerSocket listener;
    volatile Socket peer;
    volatile boolean closed;
    final int mode;
    final Context context;
    Pairing known;
    final Events events;
    interface Events {
        void waiting(String info);
        void online();
        Packet next() throws Exception;
        void received(int type, String message);
        void delivery(int status);
        boolean approve(String code) throws InterruptedException;
        void failed(String reason);
        void gone();
    }
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("pair",Context.MODE_PRIVATE);}
    static String tag(Context c){
        String key=prefs(c).getString("secret",null);
        if(key==null)return "尚未配对";
        byte[] b=Pairing.digest(Base64.decode(key,Base64.NO_WRAP));
        return String.format(Locale.ROOT,"设备码  %02X%02X %02X%02X",b[0]&255,b[1]&255,b[2]&255,b[3]&255);
    }
    Transport(Context ctx,int mode,Events e) {
        this.context=ctx;this.mode=mode;this.events=e;
        SharedPreferences p=prefs(ctx);
        if(p.contains("pin")||p.contains("secret"))
            known=new Pairing(Base64.decode(p.getString("pin",""),Base64.NO_WRAP),
                Base64.decode(p.getString("secret",""),Base64.NO_WRAP));
    }
    static String hotspotIP() {
        try {
            for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces())){
                String name=n.getName();
                if(!name.matches("ap[0-9]+|softap[0-9]*|swlan[0-9]+|wlan1|bridged_ap.*")) continue;
                for(InetAddress a:Collections.list(n.getInetAddresses()))
                    if(a instanceof Inet4Address && a.isSiteLocalAddress())return a.getHostAddress();
            }
        } catch(Exception ignored){}
        return "";
    }
    boolean local(Socket sock){
        InetAddress remote=sock.getInetAddress(),dest=sock.getLocalAddress();
        if(remote.isLoopbackAddress() && dest.isLoopbackAddress())return false;
        if(!(remote instanceof Inet4Address)||!remote.isSiteLocalAddress()||!dest.isSiteLocalAddress())return false;
        String ap=hotspotIP();
        if(!ap.isEmpty()&&!dest.getHostAddress().equals(ap))return false;
        byte[] a=remote.getAddress(),b=dest.getAddress();
        return a.length==4&&b.length==4&&a[0]==b[0]&&a[1]==b[1]&&a[2]==b[2];
    }
    void run(){
        try(ServerSocket server=new ServerSocket()){
            listener=server;if(closed)return;
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress("0.0.0.0",PORT),3);
            server.setSoTimeout(2500);
            events.waiting("请打开电脑上的「拍贴」");
            while(!closed){
                try(Socket sock=server.accept()){
                    peer=sock;
                    if(closed||!local(sock))continue;
                    sock.setTcpNoDelay(true);sock.setSoTimeout(6500);
                    // The PC connects outwards, then acts as TLS server. No Windows inbound port.
                    try(SSLSocket s=Pairing.open(sock,known)){
                        if(known==null){
                            Pairing enrolled=Pairing.enroll(s,events::approve);
                            if(closed)return;
                            if(enrolled==null){
                                events.failed("配对未完成。请检查电脑是否已配对其他手机，再重试。");return;
                            }
                            if(!prefs(context).edit().putString("pin",Base64.encodeToString(enrolled.pin,Base64.NO_WRAP))
                                    .putString("secret",Base64.encodeToString(enrolled.secret,Base64.NO_WRAP)).commit()){
                                events.failed("配对保存失败。请在两端解除配对后重试。");return;
                            }
                            known=enrolled;
                            events.waiting("配对成功，正在重连");continue;
                        }
                        s.setSoTimeout(30000);
                        if(!known.login(s,mode)){events.failed("配对不一致。请核实电脑，在两端解除配对后重试。");return;}
                        DataInputStream in=new DataInputStream(s.getInputStream());
                        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
                        events.online();
                        try {
                            while(!closed){
                                Packet frame=events.next();
                                if(closed)break;
                                int r=Packet.send(frame,s,in,out,context);
                                if(frame!=null)events.delivery(r);
                                if(frame!=null&&mode!=LIVE)return;
                                int down=in.readUnsignedByte();
                                if(down!=0) {
                                    boolean ok=Packet.accept(down,in,context,events);
                                    out.writeByte(ok?'K':'E');out.flush();
                                }
                            }
                        } finally {events.gone();}
                    } catch(SSLException bad){if(!closed)events.waiting("连接校验失败，请核对电脑、时间和配对状态");}
                    catch(InterruptedException ie){return;}
                    catch(Exception ex){if(!closed)android.util.Log.w("PhotoPaste","Network "+ex.getClass().getSimpleName());if(!closed)events.waiting("连接中断，等待电脑重连");}
                } catch(SocketTimeoutException timeout){}
                finally {peer=null;}
            }
        } catch(Exception e){if(!closed)events.failed(e instanceof BindException?"端口正忙，请稍后重试":"连接服务未能启动，请重新连接热点");}
        finally {listener=null;}
    }
    void close(){
        closed=true;
        try{Socket s=peer;if(s!=null)s.close();}catch(Exception ignored){}
        try{ServerSocket s=listener;if(s!=null)s.close();}catch(Exception ignored){}
    }
}
