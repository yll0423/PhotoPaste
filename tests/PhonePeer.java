package io.github.yll0423.photopaste;

import java.net.*;
import java.io.*;
import javax.net.ssl.*;

public final class PhonePeer {
    static void require(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args) throws Exception {
        try(ServerSocket listener=new ServerSocket(0,2,InetAddress.getByName("127.0.0.1"))){
            listener.setSoTimeout(20000);
            System.out.println(listener.getLocalPort());
            Pairing known=null;
            for(int i=0;i<8;i++){
                try(Socket sock=listener.accept()){
                    sock.setSoTimeout(10000);
                    try(SSLSocket secure=Pairing.open(sock,i<3||i==4?null:known)){
                        switch(i){
                        case 0: require(Pairing.enroll(secure,code->false)==null);break;
                        case 1: require(Pairing.enroll(secure,code->true)==null);break;
                        case 2:
                            known=Pairing.enroll(secure,code->{System.out.println(code);return true;});
                            require(known!=null);break;
                        case 3:
                            require(known.login(secure,2));
                            DataOutputStream out=new DataOutputStream(secure.getOutputStream());
                            out.writeByte(8);out.writeInt(128);out.write(new byte[128]);out.flush();
                            require(secure.getInputStream().read()=='K');break;
                        case 4: require(Pairing.enroll(secure,code->{throw new AssertionError();})==null);break;
                        case 5: require(!new Pairing(known.pin,new byte[32]).login(secure,1));break;
                        case 6: throw new AssertionError("unexpected PC trusted");
                        case 7: require(!known.login(secure,1));break;
                        }
                    }catch(SSLHandshakeException expected){if(i!=6)throw expected;}
                }
            }
            System.out.println("PASS");
        }
    }
}
