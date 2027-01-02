package top.luotiany1.mcqq.crossplay;

import java.lang.instrument.*;
import java.security.ProtectionDomain;
import java.security.MessageDigest;
import java.net.JarURLConnection;
import java.io.InputStream;
import java.util.*;

/** Standard Java 8 instrumentation entrypoint; never attaches to a process by itself. */
public final class LegacyAgent {
    public static final String VERSION = "0.4.3";
    public static void premain(String options, Instrumentation instrumentation) throws Exception { install(options, instrumentation, false); }
    public static void agentmain(String options, Instrumentation instrumentation) throws Exception { install(options, instrumentation, true); }
    private static synchronized void install(String options, Instrumentation instrumentation, boolean attached) throws Exception {
        if (System.getProperty("vanillamaster.agent") != null) throw new IllegalStateException("Already installed");
        if (options != null && !options.isEmpty() && !options.equals("java")) throw new IllegalArgumentException("Java UI only");
        if (!System.getProperty("java.specification.version", "").equals("1.8")) throw new UnsupportedOperationException("Java 8 adapter");
        verifyClient();
        System.setProperty("vanillamaster.status", "loading");
        System.setProperty("vanillamaster.ui", "java");
        // Resolve the transformer before callbacks can re-enter its class definition on Java 8.
        LegacyTransformer.target("");
        ClassFileTransformer transformer = new ClassFileTransformer() {
            @Override public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes) {
                try { return LegacyTransformer.transform(name, bytes); }
                catch (RuntimeException failure) {
                    System.setProperty("vanillamaster.native.ready", "false");
                    System.setProperty("vanillamaster.status", "failed:unsupported 1.12.2 class layout"); throw failure;
                }
            }
        };
        instrumentation.addTransformer(transformer, true);
        if (attached) {
            List<Class<?>> selected = new ArrayList<>();
            for (Class<?> type : instrumentation.getAllLoadedClasses()) if (LegacyTransformer.target(type.getName().replace('.', '/'))) {
                if (!instrumentation.isModifiableClass(type)) throw new UnsupportedOperationException("Unmodifiable client");
                selected.add(type);
            }
            instrumentation.retransformClasses(selected.toArray(new Class<?>[0]));
        }
        if (System.getProperty("vanillamaster.status", "").startsWith("failed:")) throw new IllegalStateException("Agent hook failed");
        System.setProperty("vanillamaster.agent", "java8");
        VanillaModules.agentInstalled("java8-agent", VERSION);
        System.setProperty("vanillamaster.native.ready", "true");
        // The tick hook sets ready after the client initializes, never after installation alone.
    }
    private static void verifyClient() throws Exception {
        java.net.URL resource = ClassLoader.getSystemResource("bib.class");
        if (resource == null || !resource.getProtocol().equals("jar")) throw new UnsupportedOperationException("Not an official vanilla client");
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        try (InputStream input = ((JarURLConnection)resource.openConnection()).getJarFileURL().openStream()) {
            byte[] buffer = new byte[65536]; for (int count; (count = input.read(buffer)) >= 0;) digest.update(buffer, 0, count);
        }
        StringBuilder hex = new StringBuilder(); for (byte value : digest.digest()) hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
        if (!hex.toString().equals("0f275bc1547d01fa5f56ba34bdc87d981ee12daf")) throw new UnsupportedOperationException("Unsupported 1.12.2 client artifact");
        System.setProperty("vanillamaster.game.version", "1.12.2");
    }
}
