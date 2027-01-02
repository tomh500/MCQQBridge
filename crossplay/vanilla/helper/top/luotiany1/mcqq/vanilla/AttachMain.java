package top.luotiany1.mcqq.vanilla;

import com.sun.tools.attach.VirtualMachine;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Properties;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

/** The UI can select an owned vanilla client, never an arbitrary agent or entrypoint. */
public final class AttachMain {
    private static final String MAIN = "net.minecraft.client.main.Main";

    public static void main(String[] args) {
        try {
            if (args.length == 1 && args[0].equals("list")) {
                // PerfData discovery can be unavailable while the JVM's explicit Attach API works.
                ProcessHandle.allProcesses().filter(AttachMain::javaProcess).forEach(process -> {
                    String pid = Long.toString(process.pid());
                    if (!sameOwner(pid)) return;
                    try {
                        VirtualMachine vm = VirtualMachine.attach(pid);
                        try {
                            Properties properties = vm.getSystemProperties();
                            if (vanillaMain(properties) && modernVersion(version(properties)))
                                System.out.println("CLIENT\t" + pid);
                        } finally { vm.detach(); }
                    } catch (Exception unavailable) { }
                });
            } else if (args.length == 3 && args[0].equals("attach") && args[1].matches("[0-9]{1,10}")
                    && args[2].equals("0")) {
                attach(args[1]);
            } else throw new IllegalArgumentException("Invalid tool request");
        } catch (Exception failure) {
            // JVM properties and launch arguments may contain account tokens. Never print them or exception messages.
            System.out.println("ERROR\t" + failure.getClass().getSimpleName());
            System.exit(1);
        }
    }

    private static boolean javaProcess(ProcessHandle process) {
        String executable = process.info().command().orElse("");
        String name = Path.of(executable.isEmpty() ? "." : executable).getFileName().toString();
        return name.equalsIgnoreCase("java.exe") || name.equalsIgnoreCase("javaw.exe");
    }

    private static boolean vanillaMain(Properties properties) {
        String name = properties.getProperty("sun.java.command", "");
        return name.equals(MAIN) || name.startsWith(MAIN + " ");
    }

    private static boolean sameOwner(String pid) {
        String owner = ProcessHandle.current().info().user().orElse("");
        return !owner.isEmpty() && ProcessHandle.of(Long.parseLong(pid)).filter(ProcessHandle::isAlive)
                .flatMap(process -> process.info().user()).filter(owner::equalsIgnoreCase).isPresent();
    }

    private static void attach(String pid) throws Exception {
        if (!sameOwner(pid) || !ProcessHandle.of(Long.parseLong(pid)).filter(AttachMain::javaProcess).isPresent())
            throw new SecurityException("Not an owned vanilla client");
        Path root = Path.of(AttachMain.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
        Path dll = root.resolve("VanillaMaster-0.4.3.dll");
        check(dll, PayloadPins.DLL);
        check(root.resolve("VanillaMaster-0.4.3.jar"), PayloadPins.JAR);
        var vm = VirtualMachine.attach(pid);
        try {
            Properties properties = vm.getSystemProperties();
            if (!vanillaMain(properties)) throw new SecurityException("Not a vanilla main class");
            if (!properties.getProperty("java.specification.version", "").equals("25")
                    || !properties.getProperty("sun.arch.data.model", "").equals("64"))
                throw new UnsupportedOperationException("Requires Java 25 x64");
            String version = version(properties);
            if (!modernVersion(version)) throw new UnsupportedOperationException("Unsupported Minecraft");
            if (properties.getProperty("vanillamaster.version") != null) {
                System.out.println("ALREADY\t" + properties.getProperty("vanillamaster.mods", ""));
                return;
            }
            vm.loadAgentPath(dll.toString(), "voice=0");
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(20);
            do {
                properties = vm.getSystemProperties();
                String status = properties.getProperty("vanillamaster.status", "");
                if (status.equals("ready") && properties.getProperty("vanillamaster.version", "").equals("0.4.3")
                        && properties.getProperty("vanillamaster.mods", "").isEmpty()) {
                    System.out.println("OK\t" + version);
                    return;
                }
                if (status.startsWith("failed:")) throw new IllegalStateException("Client initialization failed");
                Thread.sleep(100);
            } while (System.nanoTime() - deadline < 0);
            throw new java.util.concurrent.TimeoutException("Client did not acknowledge");
        } finally { vm.detach(); }
    }

    private static String version(Properties properties) throws Exception {
        String classpath = properties.getProperty("java.class.path", "");
        for (String file : classpath.split(Pattern.quote(File.pathSeparator))) {
            String lower = file.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("fabric-loader") || lower.contains("quilt-loader") || lower.contains("fmlloader"))
                throw new UnsupportedOperationException("Use the loader's Master instead");
        }
        for (String file : classpath.split(Pattern.quote(File.pathSeparator))) {
            Path path = Path.of(file);
            if (!file.endsWith(".jar") || !Files.isRegularFile(path)) continue;
            try (var jar = new JarFile(path.toFile())) {
                if (jar.getJarEntry("net/minecraft/client/Minecraft.class") == null) continue;
                var entry = jar.getJarEntry("version.json");
                if (entry == null || entry.getSize() > 16384) continue;
                try (var input = jar.getInputStream(entry)) {
                    String json = new String(input.readNBytes(16384), StandardCharsets.UTF_8);
                    var match = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
                    if (match.find()) return match.group(1);
                }
            }
        }
        throw new UnsupportedOperationException("Vanilla client version could not be verified");
    }

    private static void check(Path file, String expected) throws Exception {
        try (var input = Files.newInputStream(file)) {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            for (int count; (count = input.read(buffer)) >= 0;) digest.update(buffer, 0, count);
            if (!HexFormat.of().formatHex(digest.digest()).equals(expected)) throw new SecurityException("Payload changed");
        }
    }

    private static boolean modernVersion(String version) {
        var match = Pattern.compile("([0-9]+)\\.([0-9]+)(?:[.-].*)?").matcher(version);
        if (!match.matches()) return false;
        try { int year = Integer.parseInt(match.group(1)), release = Integer.parseInt(match.group(2));
            return year > 26 || year == 26 && release >= 2;
        } catch (NumberFormatException invalid) { return false; }
    }
}
