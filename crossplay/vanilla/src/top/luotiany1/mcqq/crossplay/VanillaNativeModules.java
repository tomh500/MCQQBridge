package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Loads only native modules embedded in this local distribution. */
final class VanillaNativeModules {
    private VanillaNativeModules() {}
    static void load(String filename) throws Exception {
        if (!System.getProperty("os.name", "").startsWith("Windows") || !System.getProperty("os.arch", "").equals("amd64"))
            throw new UnsupportedOperationException("Native module requires Windows x64");
        byte[] bytes;
        try (var input = VanillaNativeModules.class.getResourceAsStream("/META-INF/vanillamaster/windows-x64/" + filename)) {
            if (input == null) throw new IOException("Missing embedded native module");
            bytes = input.readAllBytes();
        }
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        Path base = Path.of(System.getProperty("vanillamaster.cache.root", Path.of(System.getProperty("user.home"),
                "AppData", "Local", "VanillaMaster").toString()), VanillaMaster.VERSION, digest);
        Files.createDirectories(base);
        Path target = base.resolve(filename);
        if (!Files.exists(target)) {
            Path staged = Files.createTempFile(base, "module-", ".tmp");
            try {
                Files.write(staged, bytes);
                try { Files.move(staged, target); }
                catch (java.nio.file.FileAlreadyExistsException competing) { }
            } finally { Files.deleteIfExists(staged); }
        }
        if (!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(target)),
                MessageDigest.getInstance("SHA-256").digest(bytes))) throw new SecurityException("Native module checksum mismatch");
        System.load(target.toAbsolutePath().toString());
    }
}
