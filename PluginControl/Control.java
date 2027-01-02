package top.luotiany1.plugincontrol;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;

abstract class Control<P,D> {
    static final String USAGE = "pluginctl load <file.jar> | unload <name> | reload <name> [file.jar]";
    private final File directory;
    private boolean busy;

    Control(File directory) { this.directory = directory; }
    abstract P find(String name);
    abstract File source(P plugin) throws Exception;
    abstract String name(P plugin);
    abstract D inspect(File file, P previous) throws Exception;
    abstract void unload(P plugin) throws Exception;
    abstract P load(File file, D description) throws Exception;

    static void require(boolean valid, String message) {
        if (!valid) throw new IllegalStateException(message);
    }

    static Object field(Class<?> owner, Object instance, String key) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(key);
        field.setAccessible(true);
        return field.get(instance);
    }

    static boolean contains(Collection<String> names, String target) {
        return names.stream().anyMatch(target::equalsIgnoreCase);
    }

    static void dependencies(Object manager, String name, Collection<String> hard,
                             Collection<String> soft) throws Exception {
        Object graph;
        try {
            graph = field(manager.getClass(), manager, "dependencyGraph");
        } catch (NoSuchFieldException legacy) {
            if (manager.getClass().getName().equals("org.bukkit.plugin.SimplePluginManager")) return;
            throw legacy;
        }
        Class<?> type = Class.forName("com.google.common.graph.MutableGraph");
        if (hard == null) {
            type.getMethod("removeNode", Object.class).invoke(graph, name);
            return;
        }
        java.lang.reflect.Method edge = type.getMethod("putEdge", Object.class, Object.class);
        for (String dep : hard) edge.invoke(graph, name, dep);
        for (String dep : soft) edge.invoke(graph, name, dep);
    }

    File local(String filename) throws Exception {
        require(filename.matches("[^/\\\\:]+\\.jar"), "Expected a local jar filename");
        Path root = directory.toPath().toRealPath();
        Path path = root.resolve(filename);
        require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                && root.equals(path.toRealPath().getParent()), "Missing or unsafe jar");
        return path.toFile();
    }

    static void verify(File file, String name, String main) throws Exception {
        require(name.matches("[A-Za-z0-9_\\-][A-Za-z0-9_.\\-]*")
                && !name.equalsIgnoreCase("PluginControl"), "Invalid or protected plugin name");
        try (JarFile jar = new JarFile(file)) {
            require(jar.getJarEntry(main.replace('.', '/') + ".class") != null, "Missing main class");
            require(jar.getManifest() == null ||
                    jar.getManifest().getMainAttributes().getValue("Class-Path") == null,
                    "External manifest class path is unsupported");
        }
    }

    synchronized String execute(String... args) throws Exception {
        require(!busy, "Plugin operation in progress");
        busy = true;
        try {
            require(args.length >= 2, USAGE);
            P old = null;
            File file;
            switch (args[0]) {
                case "load": {
                    require(args.length == 2, USAGE);
                    file = local(args[1]);
                    break;
                }
                case "unload":
                case "reload": {
                    boolean stop = args[0].equals("unload");
                    require(args.length == 2 || (!stop && args.length == 3), USAGE);
                    old = find(args[1]);
                    require(old != null && name(old).equalsIgnoreCase(args[1])
                            && !name(old).equalsIgnoreCase("PluginControl"), "Unknown or protected plugin");
                    File original = source(old);
                    require(original.getCanonicalFile().equals(local(original.getName())), "Outside plugins");
                    if (stop) {
                        unload(old);
                        return "Unloaded " + name(old);
                    }
                    file = local(args.length == 3 ? args[2] : original.getName());
                    break;
                }
                default: throw new IllegalArgumentException(USAGE);
            }
            D description = inspect(file, old);
            if (old != null) unload(old);
            try {
                return "Loaded " + name(load(file, description));
            } catch (Exception | LinkageError failure) {
                if (old != null) throw new IllegalStateException("Old plugin unloaded, replacement failed", failure);
                throw failure;
            }
        } finally {
            busy = false;
        }
    }
}
