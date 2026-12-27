package io.github.yll0423.photopaste;

import java.io.*;
import java.net.Socket;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Locale;
import javax.net.ssl.*;

// No Android dependencies: the protocol is also exercised against the real Windows receiver in tests.
final class Pairing {
    static final int MAGIC=0x50503035, PAIR=4;
    final byte[] pin,secret;
    interface Confirm { boolean approve(String code) throws InterruptedException; }
    Pairing(byte[] pin,byte[] secret) {
        if(pin==null||secret==null||pin.length!=32||secret.length!=32)throw new IllegalArgumentException();
        this.pin=pin.clone();this.secret=secret.clone();
    }
    static byte[] digest(byte[] data){
        try{return MessageDigest.getInstance("SHA-256").digest(data);}
        catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    static String display(byte[] certPin,byte[] verifier) {
        byte[] both=new byte[64];
        System.arraycopy(certPin,0,both,0,32);
        System.arraycopy(verifier,0,both,32,32);
        byte[] result=digest(both);
        StringBuilder text=new StringBuilder();
        for(int i=0;i<8;i++){
            if(i>0 && i%2==0)text.append(' ');
            text.append(String.format(Locale.ROOT,"%02X",result[i]&255));
        }
        return text.toString();
    }
    static SSLSocket open(Socket sock,Pairing known) throws Exception {
        SSLContext context=SSLContext.getInstance("TLS");
        context.init(null,new TrustManager[]{new X509TrustManager(){
            public void checkServerTrusted(X509Certificate[] chain,String auth) throws CertificateException{
                if(chain==null||chain.length!=1)throw new CertificateException("Invalid certificate chain");
                chain[0].checkValidity();
                if(known!=null && !MessageDigest.isEqual(known.pin,digest(chain[0].getEncoded())))
                    throw new CertificateException("Unrecognized PC");
                // During enrollment the self-signed certificate is authenticated by comparing
                // the code on BOTH screens. No photos or existing credentials are sent here.
                try{chain[0].verify(chain[0].getPublicKey());}
                catch(GeneralSecurityException e){throw new CertificateException(e);}
            }
            public void checkClientTrusted(X509Certificate[] chain,String auth) throws CertificateException{
                throw new CertificateException();
            }
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
        }},new SecureRandom());
        SSLSocket s=(SSLSocket)context.getSocketFactory().createSocket(sock,"PhotoPaste.local",sock.getPort(),true);
        s.setUseClientMode(true);
        s.setEnabledProtocols(new String[]{"TLSv1.2"});
        s.startHandshake();
        return s;
    }
    static Pairing enroll(SSLSocket s,Confirm confirm) throws Exception {
        s.setSoTimeout(120000);
        byte[] certPin=digest(s.getSession().getPeerCertificates()[0].getEncoded());
        byte[] secret=new byte[32];new SecureRandom().nextBytes(secret);
        byte[] verifier=digest(secret);
        DataOutputStream out=new DataOutputStream(s.getOutputStream());
        InputStream in=s.getInputStream();
        out.writeInt(MAGIC);out.writeByte(PAIR);out.write(verifier);out.flush();
        if(in.read()!='P')return null;
        boolean ok=confirm.approve(display(certPin,verifier));
        out.writeByte(ok?'Y':'N');out.flush();
        if(in.read()!='Y'||!ok)return null;
        out.write(secret);out.flush();
        return in.read()=='K'?new Pairing(certPin,secret):null;
    }
    boolean login(SSLSocket s,int mode) throws Exception {
        if(!MessageDigest.isEqual(pin,digest(s.getSession().getPeerCertificates()[0].getEncoded())))
            throw new SSLException("Unrecognized PC");
        DataOutputStream out=new DataOutputStream(s.getOutputStream());
        out.writeInt(MAGIC);out.writeByte(mode);out.write(secret);out.flush();
        return s.getInputStream().read()=='Y';
    }
}
