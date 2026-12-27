package cn.local.photopaste;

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
    static final int MAGIC = 0x50503034;
    static final int LIVE = 1, TEST = 2, SETUP = 3;
    volatile ServerSocket listener;
    volatile Socket peer;
    volatile boolean closed;
    final int mode;
    final Context context;
    final byte[] identity;
    final SSLSocketFactory tls;
    final Events events;
    interface Events {
        void waiting(String info);
        void online();
        Packet next() throws Exception;
        void received(int type, String message);
        void delivery(int status);
        void paired();
        void failed(String reason);
        void gone();
    }
    static byte[] identity(Context ctx) {
        SharedPreferences prefs=ctx.getSharedPreferences("local",Context.MODE_PRIVATE);
        String key=prefs.getString("key",null);
        if(key!=null) return Base64.decode(key,Base64.NO_WRAP);
        byte[] b=new byte[32]; new SecureRandom().nextBytes(b);
        if(!prefs.edit().putString("key",Base64.encodeToString(b,Base64.NO_WRAP)).commit())
            throw new IllegalStateException();
        return b;
    }
    static String tag(Context ctx) {
        try {
            byte[] b=MessageDigest.getInstance("SHA-256").digest(identity(ctx));
            return String.format(Locale.ROOT,"%02X%02X %02X%02X",b[0]&255,b[1]&255,b[2]&255,b[3]&255);
        } catch(Exception e){return "—";}
    }
    Transport(Context ctx,int mode,Events e) throws Exception {
        this.context=ctx;this.mode=mode;this.events=e;
        identity=identity(ctx);
        final X509Certificate allowed;
        try(InputStream stream=ctx.getResources().openRawResource(R.raw.receiver)){
            allowed=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(stream);
        }
        SSLContext ssl=SSLContext.getInstance("TLS");
        // Only the exact desktop certificate embedded at build time is accepted.
        ssl.init(null,new TrustManager[]{new X509TrustManager(){
            public void checkServerTrusted(X509Certificate[] chain,String type) throws CertificateException {
                if(chain==null||chain.length<1|| !allowed.equals(chain[0])) throw new CertificateException("Unpaired receiver");
                chain[0].checkValidity();
            }
            public void checkClientTrusted(X509Certificate[] chain,String type) throws CertificateException{
                throw new CertificateException();
            }
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[]{allowed};}
        }},new SecureRandom());
        tls=ssl.getSocketFactory();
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
        if(remote.isLoopbackAddress() && dest.isLoopbackAddress())return mode==SETUP;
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
                    try(SSLSocket s=(SSLSocket)tls.createSocket(sock,"PhotoPaste.local",PORT,true)){
                        s.setUseClientMode(true);
                        s.setEnabledProtocols(new String[]{"TLSv1.2"});
                        s.startHandshake();
                        s.setSoTimeout(30000);
                        DataInputStream in=new DataInputStream(s.getInputStream());
                        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
                        out.writeInt(MAGIC);out.writeByte(mode);out.write(identity);out.flush();
                        int answer=in.read();
                        if(answer=='U'&&mode==SETUP&&sock.getInetAddress().isLoopbackAddress()){
                            events.paired();continue;
                        }
                        if(answer!='Y') {events.waiting("请在电脑端核对配对码");continue;}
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
                    } catch(SSLException bad){if(!closed)events.waiting("请确认电脑运行的是本机配套版本");}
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
