import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import javax.net.ssl.*;
import top.luotiany1.mcqq.crossplay.Legacy17Tunnel;

public class TlsProbe {
    static final String SUITE = "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384";
    static final ByteBuffer empty = ByteBuffer.allocate(0);
    static void configure(SSLEngine engine, boolean client) throws Exception {
        engine.setUseClientMode(client);
        engine.setEnabledProtocols(new String[]{"TLSv1.2"});
        engine.setEnabledCipherSuites(new String[]{SUITE});
        engine.beginHandshake();
    }
    static boolean advance(SSLEngine engine, ByteBuffer input, ByteBuffer output) throws Exception {
        switch (engine.getHandshakeStatus()) {
            case NEED_TASK:
                for (Runnable task; (task=engine.getDelegatedTask())!=null;) task.run();
                return true;
            case NEED_WRAP:
                SSLEngineResult wrap = engine.wrap(empty, output);
                if (wrap.getStatus() != SSLEngineResult.Status.OK) throw new SSLException(wrap.toString());
                return wrap.bytesProduced() > 0;
            case NEED_UNWRAP:
                if (input.position()==0) return false;
                input.flip();
                SSLEngineResult unwrap = engine.unwrap(input, ByteBuffer.allocate(65536));
                input.compact();
                if (unwrap.getStatus() != SSLEngineResult.Status.OK && unwrap.getStatus() != SSLEngineResult.Status.BUFFER_UNDERFLOW)
                    throw new SSLException(unwrap.toString());
                return unwrap.bytesConsumed() > 0;
            default: return false;
        }
    }
    static boolean done(SSLEngine a) {
        return a.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING;
    }
    public static void main(String[] args) throws Exception {
        Path identity=Paths.get(args[0]);
        SSLContext client;
        try (InputStream in=Files.newInputStream(identity.resolve("cluster.cer"))) {
            client=Legacy17Tunnel.clientContext(in);
        }
        SSLContext server;
        char[] password=new String(Files.readAllBytes(identity.resolve("password.txt")),"UTF-8").trim().toCharArray();
        try (InputStream in=Files.newInputStream(identity.resolve("cluster.p12"))) {
            server=Legacy17Tunnel.serverContext(in,password);
        } finally { java.util.Arrays.fill(password,'\0'); }
        SSLEngine a=client.createSSLEngine("localhost",25566);
        SSLEngine b=server.createSSLEngine();
        configure(a,true); configure(b,false);
        ByteBuffer ab=ByteBuffer.allocate(131072), ba=ByteBuffer.allocate(131072);
        for(int i=0;i<1000 && !(done(a)&&done(b));i++){
            boolean progress=advance(a,ba,ab)|advance(b,ab,ba);
            if(!progress)throw new SSLException("Handshake stalled");
        }
        if(!done(a)||!done(b)||!SUITE.equals(a.getSession().getCipherSuite())||!SUITE.equals(b.getSession().getCipherSuite()))
            throw new SSLException("Wrong negotiated suite");
        ByteBuffer payload=ByteBuffer.wrap(new byte[]{71,65,76,23,1,0,5});
        ByteBuffer cipher=ByteBuffer.allocate(65536), plain=ByteBuffer.allocate(65536);
        a.wrap(payload,cipher); cipher.flip(); b.unwrap(cipher,plain); plain.flip();
        if(!plain.equals(ByteBuffer.wrap(new byte[]{71,65,76,23,1,0,5})))throw new SSLException("Payload mismatch");
        System.out.println("TLS 1.2 AES-256-GCM pinned identity and encrypted payload: PASS");
    }
}
