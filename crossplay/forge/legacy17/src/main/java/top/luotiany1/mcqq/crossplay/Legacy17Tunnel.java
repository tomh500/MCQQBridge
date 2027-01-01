package top.luotiany1.mcqq.crossplay;

import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import java.util.concurrent.*;
import javax.net.ssl.*;

/** Authenticated 1.7.10 ingress. All Minecraft bytes travel inside TLS. */
public final class Legacy17Tunnel {
    public static final int PORT = 25566;
    private static final String SUITE = "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384";
    private static final int MAGIC = 0x47414c17;
    private static final int VERSION = 1;
    private static final int TIMEOUT = 10000;

    private Legacy17Tunnel() {}

    public static SSLContext clientContext(InputStream certificate) throws GeneralSecurityException {
        if (certificate == null) throw new GeneralSecurityException("Missing group certificate");
        final X509Certificate trusted = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(certificate);
        X509TrustManager pin = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[] {trusted}; }
            public void checkClientTrusted(X509Certificate[] c, String a) throws CertificateException {
                throw new CertificateException("Unexpected peer");
            }
            public void checkServerTrusted(X509Certificate[] c, String a) throws CertificateException {
                if (c == null || c.length == 0 || !trusted.equals(c[0]))
                    throw new CertificateException("Group identity mismatch");
                trusted.checkValidity();
            }
        };
        SSLContext context = SSLContext.getInstance("TLSv1.2");
        context.init(null, new TrustManager[] {pin}, new SecureRandom());
        return context;
    }

    public static SSLContext serverContext(InputStream keys, char[] password) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(keys, password);
        KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(store, password);
        SSLContext context = SSLContext.getInstance("TLSv1.2");
        context.init(factory.getKeyManagers(), null, new SecureRandom());
        return context;
    }

    public static SSLSocket connect(SSLContext context, String host, int port) throws IOException {
        Socket raw = new Socket();
        try {
            raw.connect(new InetSocketAddress(host, port), TIMEOUT);
            SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket(raw, host, port, true);
            socket.setEnabledProtocols(new String[] {"TLSv1.2"});
            socket.setEnabledCipherSuites(new String[] {SUITE});
            socket.setSoTimeout(TIMEOUT);
            socket.startHandshake();
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.writeInt(MAGIC);
            out.writeByte(VERSION);
            out.writeShort(5); // Minecraft 1.7.10 wire protocol
            out.flush();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            if (in.readInt() != MAGIC || in.readUnsignedByte() != VERSION || in.readUnsignedByte() != 1)
                throw new IOException("ForgeMaster ingress rejected");
            socket.setSoTimeout(0);
            return socket;
        } catch (IOException | RuntimeException failure) {
            raw.close();
            throw failure;
        }
    }

    public static SSLServerSocket listen(SSLContext context, InetSocketAddress address) throws IOException {
        SSLServerSocket listener = (SSLServerSocket) context.getServerSocketFactory().createServerSocket();
        listener.setEnabledProtocols(new String[] {"TLSv1.2"});
        listener.setEnabledCipherSuites(new String[] {SUITE});
        listener.bind(address);
        return listener;
    }

    public static void serve(SSLSocket connection, InetSocketAddress backend) throws IOException {
        serve(connection, backend, null);
    }

    private static void serve(SSLSocket connection, InetSocketAddress backend, Legacy17Admission admission) throws IOException {
        int slot = 0;
        try (SSLSocket socket = connection; Socket target = new Socket()) {
            socket.setSoTimeout(TIMEOUT);
            socket.startHandshake();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            if (in.readInt() != MAGIC || in.readUnsignedByte() != VERSION || in.readUnsignedShort() != 5)
                throw new IOException("Unsupported ForgeMaster ingress");
            if (admission != null) slot = admission.acquire(socket);
            target.connect(backend, TIMEOUT);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.writeInt(MAGIC);
            out.writeByte(VERSION);
            out.writeByte(1);
            out.flush();
            socket.setSoTimeout(0);
            relay(socket, target);
        } finally { if (admission != null && slot != 0) admission.release(slot); }
    }

    public static void relay(Socket a, Socket b) throws IOException {
        Thread reverse = new Thread(() -> {
            try { copy(b, a); } catch (IOException ignored) {} finally { close(a); close(b); }
        }, "ForgeMaster-17-reverse");
        reverse.setDaemon(true);
        reverse.start();
        try { copy(a, b); } finally { close(a); close(b); }
    }

    private static void copy(Socket source, Socket target) throws IOException {
        InputStream in = source.getInputStream();
        OutputStream out = target.getOutputStream();
        byte[] bytes = new byte[16384];
        for (int size; (size = in.read(bytes)) != -1;) {
            out.write(bytes, 0, size);
            out.flush();
        }
    }

    static void close(Closeable resource) {
        if (resource != null) try { resource.close(); } catch (IOException ignored) {}
    }

    /** Standalone listener. LuoMaster can supervise this process as a Forge ingress node. */
    public static void main(String[] args) throws Exception {
        if (args.length < 4 || args.length > 5) throw new IllegalArgumentException("Usage: <PKCS12> <password-file> <listen-port> <backend-port> [LuoMaster-admission-executable]");
        char[] password = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[1])),
                java.nio.charset.StandardCharsets.UTF_8).trim().toCharArray();
        SSLContext context;
        try (InputStream keys = new FileInputStream(args[0])) {
            context = serverContext(keys, password);
        } finally { java.util.Arrays.fill(password, '\0'); }
        InetSocketAddress backend = new InetSocketAddress("127.0.0.1", Integer.parseInt(args[3]));
        ExecutorService workers = Executors.newFixedThreadPool(64);
        Semaphore capacity = new Semaphore(64);
        try (Legacy17Admission admission = args.length == 5 ? new Legacy17Admission(args[4]) : null;
                SSLServerSocket server = listen(context, new InetSocketAddress(Integer.parseInt(args[2])))) {
            System.out.println("ForgeMaster 1.7.10 gateway listening on " + server.getLocalPort() +
                    (admission == null ? " standalone" : " LuoMaster admission enabled"));
            while (!server.isClosed()) {
                SSLSocket connection = (SSLSocket) server.accept();
                if (!capacity.tryAcquire()) { close(connection); continue; }
                workers.execute(() -> {
                    try { serve(connection, backend, admission); }
                    catch (IOException | RuntimeException failure) { close(connection); }
                    finally { capacity.release(); }
                });
            }
        } finally { workers.shutdownNow(); }
    }
}
