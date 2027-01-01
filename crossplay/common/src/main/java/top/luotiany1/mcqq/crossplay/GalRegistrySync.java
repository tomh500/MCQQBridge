package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Fetch only a locally pinned manifest. No live registry mutation or remote path selection. */
final class GalRegistrySync {
    static final String ACTION = "mastergal:registry_page_v1";
    private static final int PAGE = GalPacket.MAX_PAYLOAD;
    private final String expected;
    private int probes = 4;
    private volatile boolean busy;

    GalRegistrySync(String expected) {
        this.expected = expected;
    }

    static GalRegistry preload(Path path) throws IOException {
        GalRegistry registry = GalRegistry.load(path);
        String pin = System.getProperty("master.registry.sha256");
        if (pin != null && !registry.entries().isEmpty() && !pin.equals(registry.digest())) {
            throw new IOException("Local registry does not match master.registry.sha256");
        }
        return registry;
    }

    static <P> void attach(GalEndpoint<P> endpoint) {
        String pin = System.getProperty("master.registry.sha256");
        if (pin == null || !pin.matches("[0-9a-f]{64}")) return;
        GalRegistrySync sync = new GalRegistrySync(pin);
        endpoint.onReady(peer -> {
            if (sync.busy || sync.probes == 0 || !endpoint.canRequest(peer, ACTION)) return;
            sync.busy = true;
            sync.probes--;
            sync.fetch(bytes -> endpoint.request(peer, ACTION, bytes), Paths.get("config"))
                    .whenComplete((unused, error) -> {
                        sync.busy = false;
                        if (error != null) Logger.getLogger("Master").log(Level.WARNING,
                                "Registry download skipped", error);
                    });
        });
    }

    CompletableFuture<Void> fetch(Function<byte[], CompletableFuture<byte[]>> request, Path config) {
        byte[] digest = expected.getBytes(StandardCharsets.US_ASCII);
        return request.apply(new byte[0]).thenCompose(header -> {
            if (header.length != 68 || !Arrays.equals(digest, Arrays.copyOf(header, 64))) {
                throw new IllegalArgumentException("Unexpected registry digest");
            }
            int size = ByteBuffer.wrap(header).getInt(64);
            if (size <= 0 || size > GalRegistry.MAX_BYTES) throw new IllegalArgumentException("Invalid registry size");
            // Allow a lobby to advertise another digest, but only one full transfer per endpoint.
            probes = 0;
            byte[] data = new byte[size];
            CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
            for (int offset = 0; offset < size; offset += PAGE) {
                int start = offset;
                byte[] query = ByteBuffer.allocate(68).put(digest).putInt(start / PAGE).array();
                chain = chain.thenCompose(ignored -> request.apply(query)).thenAccept(page -> {
                    if (page.length != Math.min(PAGE, size - start)) {
                        throw new IllegalArgumentException("Invalid registry page length");
                    }
                    System.arraycopy(page, 0, data, start, page.length);
                });
            }
            return chain.thenRunAsync(() -> {
                try {
                    install(config, data, expected);
                } catch (IOException failure) {
                    throw new CompletionException(failure);
                }
            });
        });
    }

    static void install(Path config, byte[] data, String expected) throws IOException {
        GalRegistry registry = GalRegistry.parse(data);
        if (!expected.equals(registry.digest()) || !Arrays.equals(data, registry.encode())) {
            throw new IOException("Registry bytes do not match the pinned manifest");
        }
        directory(config);
        Path folder = config.resolve("mastergal");
        directory(folder);
        Path target = folder.resolve("registry.tsv");
        Path temp = Files.createTempFile(folder, "registry-", ".tmp");
        try {
            Files.write(temp, data, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            // A hard link publishes the complete file atomically and never replaces an existing name.
            Files.createLink(target, temp);
            Logger.getLogger("Master").info("Registry installed. Restart Minecraft to activate it.");
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void directory(Path path) throws IOException {
        try {
            Files.createDirectory(path);
        } catch (FileAlreadyExistsException existing) {
            BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attrs.isDirectory() || attrs.isOther() || attrs.isSymbolicLink()) throw existing;
        }
    }
}
