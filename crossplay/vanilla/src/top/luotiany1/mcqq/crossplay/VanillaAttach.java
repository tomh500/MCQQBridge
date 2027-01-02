package top.luotiany1.mcqq.crossplay;

import com.sun.tools.attach.VirtualMachine;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Explicit same-owner Java Attach; listing never opens a connection to a process. */
final class VanillaAttach {
    private static final String MAIN = "net.minecraft.client.main.Main";
    record Client(String pid) { @Override public String toString() { return "Minecraft Java · PID " + pid; } }
    static List<Client> clients() {
        return VirtualMachine.list().stream().filter(vm -> vanillaMain(vm.displayName()) && sameOwner(vm.id()))
                .map(vm -> new Client(vm.id())).toList();
    }
    static boolean vanillaMain(String command) { return command.equals(MAIN) || command.startsWith(MAIN + " "); }
    private static boolean sameOwner(String pid) {
        String owner = ProcessHandle.current().info().user().orElse("");
        return !owner.isEmpty() && ProcessHandle.of(Long.parseLong(pid)).filter(ProcessHandle::isAlive)
                .flatMap(process -> process.info().user()).filter(owner::equalsIgnoreCase).isPresent();
    }
    static String attach(Client selected, Path agent) throws Exception {
        if (!sameOwner(selected.pid()) || !Files.isRegularFile(agent)) throw new SecurityException("Invalid client or agent");
        var vm = VirtualMachine.attach(selected.pid());
        try {
            Properties properties = vm.getSystemProperties();
            if (!vanillaMain(properties.getProperty("sun.java.command", ""))) throw new SecurityException("Not Minecraft");
            String version = version(properties);
            Path selectedAgent = selectAgent(properties, agent);
            if (properties.getProperty("vanillamaster.agent") == null && properties.getProperty("vanillamaster.version") == null)
                vm.loadAgent(selectedAgent.toAbsolutePath().toString(), "java");
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(20);
            do {
                properties = vm.getSystemProperties();
                String status = properties.getProperty("vanillamaster.status", "");
                if (status.equals("ready") && VanillaMaster.VERSION.equals(properties.getProperty("vanillamaster.version")))
                    return version;
                if (status.startsWith("failed:")) throw new UnsupportedOperationException("Client rejected the adapter");
                Thread.sleep(100);
            } while (System.nanoTime() - deadline < 0);
            throw new java.util.concurrent.TimeoutException("No game-thread acknowledgement");
        } finally { vm.detach(); }
    }
    static Path selectAgent(Properties properties, Path modernAgent) throws Exception {
        String version = version(properties);
        boolean legacy = version.equals("1.12.2");
        String required = legacy ? "1.8" : "25";
        if (!properties.getProperty("java.specification.version", "").equals(required))
            throw new UnsupportedOperationException("The selected client uses an unsupported Java runtime");
        if (!legacy && !VanillaLauncher.modernVersion(version)) throw new UnsupportedOperationException("Unsupported Minecraft version");
        return legacy ? VanillaPayloads.legacyAgent() : modernAgent;
    }
    static String version(Properties properties) throws Exception {
        return version(properties.getProperty("java.class.path", ""));
    }
    static String version(String classpath) throws Exception {
        String[] files = classpath.split(Pattern.quote(File.pathSeparator));
        for (String file : files) {
            String lower = file.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("fabric-loader") || lower.contains("quilt-loader") || lower.contains("fmlloader"))
                throw new UnsupportedOperationException("Use the loader Master");
        }
        for (String file : files) {
            Path path = Path.of(file);
            if (!file.endsWith(".jar") || !Files.isRegularFile(path)) continue;
            try (var jar = new JarFile(path.toFile())) {
                if (jar.getJarEntry("bib.class") != null && jar.getJarEntry("net/minecraft/client/main/Main.class") != null) {
                    MessageDigest digest = MessageDigest.getInstance("SHA-1");
                    try (var input = Files.newInputStream(path)) {
                        byte[] buffer = new byte[65536]; for (int count; (count = input.read(buffer)) >= 0;) digest.update(buffer, 0, count);
                    }
                    if (HexFormat.of().formatHex(digest.digest()).equals("0f275bc1547d01fa5f56ba34bdc87d981ee12daf")) return "1.12.2";
                    throw new UnsupportedOperationException("Unsupported modified legacy client");
                }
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
        throw new UnsupportedOperationException("Client version could not be verified");
    }
}
