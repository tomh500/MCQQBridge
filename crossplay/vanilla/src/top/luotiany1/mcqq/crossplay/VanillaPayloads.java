package top.luotiany1.mcqq.crossplay;

import java.io.InputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Embedded, fixed-purpose adapter; no remotely supplied executable payload is accepted. */
final class VanillaPayloads {
    private VanillaPayloads() {}
    static Path legacyAgent() throws Exception {
        byte[] bytes;
        try (InputStream input = VanillaPayloads.class.getResourceAsStream("/META-INF/vanillamaster/java8.jar")) {
            if (input == null) throw new UnsupportedOperationException("Java 8 adapter is absent from this build");
            bytes = input.readNBytes(2 * 1024 * 1024 + 1);
            if (bytes.length > 2 * 1024 * 1024) throw new SecurityException("Invalid embedded adapter");
        }
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        String local = System.getenv("LOCALAPPDATA");
        Path base = local == null || local.isBlank() ? Path.of(System.getProperty("user.home"), ".cache") : Path.of(local);
        String override = System.getProperty("vanillamaster.cache.root", "");
        if (!override.isBlank()) base = Path.of(override);
        Path directory = base.resolve("VanillaMaster").resolve(VanillaMaster.VERSION).resolve("java8").resolve(hash);
        Files.createDirectories(directory);
        Path agent = directory.resolve("VanillaMaster-java8.jar");
        if (!Files.exists(agent)) {
            Path temporary = Files.createTempFile(directory, "payload-", ".tmp");
            try {
                Files.write(temporary, bytes);
                try { Files.move(temporary, agent, StandardCopyOption.ATOMIC_MOVE); }
                catch (FileAlreadyExistsException raced) { }
            } finally { Files.deleteIfExists(temporary); }
        }
        if (Files.size(agent) != bytes.length || !MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(agent)),
                MessageDigest.getInstance("SHA-256").digest(bytes))) throw new SecurityException("Cached adapter changed");
        return agent;
    }
}
