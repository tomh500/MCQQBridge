import java.io.*;
import java.lang.module.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import java.util.zip.*;
import org.objectweb.asm.ClassReader;

public final class BundleProbe {
    public static void main(String[] args) throws Exception {
        Path artifact = Path.of(args[0]);
        Path stage = Files.createTempDirectory(Path.of(args[1]), "bundle-probe-");
        var jars = new ArrayList<Path>(); jars.add(artifact);
        try (var jar = new ZipFile(artifact.toFile())) {
            for (var entries = jar.entries(); entries.hasMoreElements();) {
                var entry = entries.nextElement();
                if (entry.getName().endsWith(".class")) {
                    byte[] bytes = jar.getInputStream(entry).readAllBytes();
                    if (new ClassReader(bytes).readUnsignedShort(6) != 52)
                        throw new AssertionError("Not Java 8: " + entry.getName());
                }
                if (entry.getName().startsWith("META-INF/jarjar/") && entry.getName().endsWith(".jar")) {
                    Path path = stage.resolve(Path.of(entry.getName()).getFileName());
                    Files.copy(jar.getInputStream(entry), path); jars.add(path);
                }
            }
        }
        ModuleFinder finder = ModuleFinder.of(jars.toArray(Path[]::new));
        var roots = new HashSet<String>();
        finder.findAll().forEach(module -> roots.add(module.descriptor().name()));
        Configuration configuration = ModuleLayer.boot().configuration().resolve(finder, ModuleFinder.of(), roots);
        ModuleLayer.defineModulesWithOneLoader(configuration, List.of(ModuleLayer.boot()), ClassLoader.getSystemClassLoader());
        System.out.println("PASS: JPMS resolves outer and all JarJar libraries without split packages");
        if (args.length > 2 && args[2].equals("master")) {
            URL[] urls = jars.stream().map(path -> { try { return path.toUri().toURL(); }
                    catch (MalformedURLException e) { throw new RuntimeException(e); } }).toArray(URL[]::new);
            try (var loader = new URLClassLoader(urls, BundleProbe.class.getClassLoader())) {
                Class<?> api = loader.loadClass("top.luotiany1.mcqq.crossplay.GalApi");
                Class<?> endpoint = loader.loadClass("top.luotiany1.mcqq.platform.neoforge.crossplay.GalEndpoint");
                Constructor<?> constructor = endpoint.getDeclaredConstructor(boolean.class, BiConsumer.class, Consumer.class);
                constructor.setAccessible(true);
                Object value = constructor.newInstance(true, (BiConsumer<Object, byte[]>) (peer, bytes) -> {},
                        (Consumer<RuntimeException>) failure -> { throw failure; });
                if (!api.isInstance(value)) throw new AssertionError("Relocated implementation has a different GalApi identity");
                api.getMethod("onReady", Consumer.class).invoke(value, (Consumer<Object>) peer -> {});
                System.out.println("PASS: relocated NeoForge endpoint implements the original public GalApi");
            }
        }
        // Probe output is local build data, never runtime state.
        for (Path path : jars.subList(1, jars.size())) Files.delete(path);
        Files.delete(stage);
    }
}
