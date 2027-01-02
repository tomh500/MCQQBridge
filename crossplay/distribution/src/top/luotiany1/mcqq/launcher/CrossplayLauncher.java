package top.luotiany1.mcqq.launcher;

import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.net.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.concurrent.TimeUnit;
import javax.swing.JOptionPane;

/** Java 8 bootstrap; the embedded modern agent retains its actual Java 25 class version. */
public final class CrossplayLauncher {
    private CrossplayLauncher() {}
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("--bundle-info")) {
            System.out.println("CrossplayMaster 1.0.0: Fabric, Forge, NeoForge; VanillaMaster Java launcher");
            return;
        }
        int feature = Integer.parseInt(System.getProperty("java.specification.version").replace("1.", ""));
        if (feature < 25) {
            if (launchModernJava(args)) return;
            String message = "现代原版客户端启动器需要 Java 25。请使用 Java 25 运行此 JAR。\n旧 Forge 客户端仍可将本文件放进 mods。";
            if (java.awt.GraphicsEnvironment.isHeadless()) System.err.println(message);
            else JOptionPane.showMessageDialog(null, message, "CrossplayMaster", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        byte[] payload;
        try (InputStream in = CrossplayLauncher.class.getResourceAsStream("/crossplaymaster/vanilla-modern.jar")) {
            if (in == null) throw new IOException("Missing VanillaMaster payload");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int count; (count = in.read(buffer)) != -1;) bytes.write(buffer, 0, count);
            payload = bytes.toByteArray();
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        StringBuilder key = new StringBuilder();
        for (byte value : digest.digest(payload)) key.append(String.format("%02x", value & 255));
        String local = System.getenv("LOCALAPPDATA");
        Path cache = Paths.get(local == null ? System.getProperty("java.io.tmpdir") : local,
                "CrossplayMaster", "cache", key.toString());
        Files.createDirectories(cache);
        Path agent = cache.resolve("VanillaMaster.jar");
        if (!Files.exists(agent) || !MessageDigest.isEqual(digest.digest(Files.readAllBytes(agent)), digest.digest(payload))) {
            Path stage = Files.createTempFile(cache, "agent-", ".jar");
            Files.write(stage, payload);
            try { Files.move(stage, agent, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(stage, agent, StandardCopyOption.REPLACE_EXISTING); }
        }
        // Common classes are package-private; keep the standalone agent in one class loader.
        URLClassLoader loader = new URLClassLoader(new URL[] {agent.toUri().toURL()}, CrossplayLauncher.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> type = findLoadedClass(name);
                    if (type == null && name.startsWith("top.luotiany1.mcqq.crossplay.")) {
                        try { type = findClass(name); } catch (ClassNotFoundException ignored) { }
                    }
                    if (type == null) type = super.loadClass(name, false);
                    if (resolve) resolveClass(type);
                    return type;
                }
            }
        };
        try {
            Class.forName("top.luotiany1.mcqq.crossplay.VanillaLauncher", true, loader)
                    .getMethod("main", String[].class).invoke(null, (Object) args);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw error;
        }
    }

    private static boolean launchModernJava(String[] args) throws Exception {
        LinkedHashSet<Path> homes = new LinkedHashSet<>();
        String configured = System.getenv("JAVA_HOME");
        if (configured != null) homes.add(Paths.get(configured));
        String programs = System.getenv("ProgramFiles");
        if (programs != null) homes.add(Paths.get(programs, "Java", "jdk-25"));
        Path current = Paths.get(System.getProperty("java.home"));
        if (current.getParent() != null) homes.add(current.getParent().resolve("jdk-25"));
        if (current.getParent() != null && current.getParent().getParent() != null)
            homes.add(current.getParent().getParent().resolve("jdk-25"));
        for (Path home : homes) {
            Path executable = home.resolve("bin/java.exe");
            if (!Files.isRegularFile(executable)) continue;
            Process probe = new ProcessBuilder(executable.toString(), "-version").redirectErrorStream(true).start();
            if (!probe.waitFor(3, TimeUnit.SECONDS)) { probe.destroy(); continue; }
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(probe.getInputStream()))) {
                for (String line; (line = reader.readLine()) != null;) output.append(line);
            }
            java.util.regex.Matcher version = java.util.regex.Pattern.compile("version \\\"(\\d+)").matcher(output);
            if (probe.exitValue() != 0 || !version.find() || Integer.parseInt(version.group(1)) < 25) continue;
            Path self = Paths.get(CrossplayLauncher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (!Files.isRegularFile(self)) return false;
            ArrayList<String> command = new ArrayList<>();
            command.add(executable.toString()); command.add("-jar"); command.add(self.toString());
            java.util.Collections.addAll(command, args);
            int status = new ProcessBuilder(command).inheritIO().start().waitFor();
            if (status != 0) System.exit(status);
            return true;
        }
        return false;
    }
}
