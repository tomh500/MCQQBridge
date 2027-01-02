package top.luotiany1.mcqq.crossplay;

import java.util.List;
import java.util.Properties;
import java.nio.file.Path;
import java.util.jar.JarFile;

/** Run with only the Master JAR: desktop launcher classes must not link Minecraft or Gson. */
public final class VanillaLauncherStandaloneTest {
    public static void main(String[] args) throws Exception {
        if (!VanillaLauncher.modernVersion("26.4") || VanillaLauncher.modernVersion("1.12.2")) throw new AssertionError();
        if (!VanillaLauncherWindow.arguments("--gameDir\nC:/test directory").equals(List.of("--gameDir", "C:/test directory"))) throw new AssertionError();
        if (!VanillaAttach.vanillaMain("net.minecraft.client.main.Main --version test")) throw new AssertionError();
        for (Class<?> type : List.of(VanillaLauncher.class, VanillaLauncherWindow.class, VanillaAttach.class))
            type.getDeclaredMethods();
        VanillaLauncher.main(new String[] {"--help"});
        Path legacy = VanillaPayloads.legacyAgent();
        if (!legacy.equals(VanillaPayloads.legacyAgent())) throw new AssertionError("Cache path unstable");
        try (JarFile jar = new JarFile(legacy.toFile())) {
            if (!jar.getManifest().getMainAttributes().getValue("Premain-Class").endsWith("LegacyAgent")) throw new AssertionError();
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (entry.getName().startsWith("net/minecraft/") || entry.getName().startsWith("org/objectweb/asm/")) throw new AssertionError("Bundled game class/unshaded ASM");
                if (entry.getName().endsWith(".class")) try (var input = new java.io.DataInputStream(jar.getInputStream(entry))) {
                    if (input.readInt() != 0xcafebabe) throw new AssertionError(); input.readUnsignedShort();
                    if (input.readUnsignedShort() > 52) throw new AssertionError("Legacy bytecode exceeds Java 8");
                }
            }
        }
        if (args.length == 2) {
            Properties old = new Properties(); old.setProperty("java.class.path", args[0]); old.setProperty("java.specification.version", "1.8");
            if (!VanillaAttach.version(old).equals("1.12.2") || !VanillaAttach.selectAgent(old, Path.of(args[1])).equals(legacy)) throw new AssertionError("Java8 Attach routed to modern agent");
            old.setProperty("java.specification.version", "25");
            try { VanillaAttach.selectAgent(old, Path.of(args[1])); throw new AssertionError("Wrong JVM accepted"); }
            catch (UnsupportedOperationException expected) { }
            var command = VanillaLauncher.routedCommand(Path.of(System.getProperty("java.home"), "bin", "java.exe"),
                    Path.of(args[1]), List.of(), args[0], List.of());
            if (!command.get(1).equals("-javaagent:" + legacy.toAbsolutePath() + "=java")) throw new AssertionError("Legacy launch routing failed");
        }
        System.out.println("PASS standalone launcher/selector linkage without Minecraft or Gson classpath");
    }
}
