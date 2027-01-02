package top.luotiany1.mcqq.crossplay;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;

/** Installed only by an explicit JVM -javaagent option or standard Attach request. */
public final class VanillaAgent {
    private VanillaAgent() {}
    public static void premain(String options, Instrumentation instrumentation) throws Exception {
        install(options, instrumentation, false);
    }
    public static void agentmain(String options, Instrumentation instrumentation) throws Exception {
        install(options, instrumentation, true);
    }
    private static synchronized void install(String options, Instrumentation instrumentation, boolean attached) throws Exception {
        if (System.getProperty("vanillamaster.agent") != null) throw new IllegalStateException("Already installed");
        if (options != null && !options.isEmpty() && !options.equals("java"))
            throw new IllegalArgumentException("The Java agent supports the Java renderer only");
        if (!System.getProperty("java.specification.version", "").equals("25"))
            throw new UnsupportedOperationException("The modern adapter requires Java 25");
        System.setProperty("vanillamaster.ui", "java");
        System.setProperty("vanillamaster.status", "loading");
        VanillaTransformer.target("");
        var transformer = new ClassFileTransformer() {
            @Override public byte[] transform(ClassLoader loader, String name, Class<?> type,
                    ProtectionDomain domain, byte[] bytes) {
                try { return VanillaTransformer.transform(name, bytes); }
                catch (RuntimeException failure) {
                    System.setProperty("vanillamaster.native.ready", "false");
                    System.setProperty("vanillamaster.status", "failed:unsupported class layout");
                    throw failure;
                }
            }
        };
        instrumentation.addTransformer(transformer, true);
        if (attached) {
            for (Class<?> type : instrumentation.getAllLoadedClasses()) {
                if (VanillaTransformer.target(type.getName().replace('.', '/'))) {
                    if (!instrumentation.isModifiableClass(type)) throw new UnsupportedOperationException("Unmodifiable game class");
                    instrumentation.retransformClasses(type);
                }
            }
        }
        if (System.getProperty("vanillamaster.status", "").startsWith("failed:"))
            throw new IllegalStateException("Game hooks could not be installed");
        System.setProperty("vanillamaster.agent", "java");
        VanillaModules.agentInstalled("java-agent", VanillaMaster.VERSION);
        System.setProperty("vanillamaster.native.ready", "true");
        // 'ready' is set by the game-thread handshake, never by successful agent loading alone.
    }
}
