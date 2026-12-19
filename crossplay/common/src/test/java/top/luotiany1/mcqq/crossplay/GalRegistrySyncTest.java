package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

public final class GalRegistrySyncTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    private static void rejects(CompletableFuture<Void> result) {
        try {
            result.join();
            throw new AssertionError("Expected registry rejection");
        } catch (CompletionException expected) {
            check(expected.getCause() instanceof IllegalArgumentException || expected.getCause() instanceof IOException);
        }
    }

    public static void main(String[] args) throws Exception {
        String property = "master.registry.sha256";
        String previous = System.clearProperty(property);
        try {
            AtomicReference<GalEndpoint<String>> client = new AtomicReference<>();
            GalEndpoint<String> backend = new GalEndpoint<>(false, (p, data) -> client.get().receive(p, data),
                    error -> { throw error; });
            backend.onRequest(GalRegistrySync.ACTION, (p, data) -> {
                throw new AssertionError("Unpinned client contacted registry");
            });
            client.set(new GalEndpoint<>(true, backend::receive, error -> { throw error; }));
            client.get().begin("test");
            check(client.get().canRequest("test", GalRegistrySync.ACTION));
        } finally {
            if (previous != null) System.setProperty(property, previous);
        }
        List<GalRegistry.Entry> entries = new ArrayList<>();
        for (int i = 0; i < 900; i++) {
            entries.add(new GalRegistry.Entry(GalRegistry.Kind.ITEM, "test:item_" + i, "minecraft:paper"));
        }
        GalRegistry registry = new GalRegistry(entries);
        byte[] data = registry.encode();
        byte[] hash = registry.digest().getBytes(StandardCharsets.US_ASCII);
        byte[] header = ByteBuffer.allocate(68).put(hash).putInt(data.length).array();
        Path root = Files.createTempDirectory("registry-sync-test");
        Path folder = root.resolve("mastergal");
        Path file = folder.resolve("registry.tsv");
        try {
            GalRegistrySync sync = new GalRegistrySync(registry.digest());
            Function<byte[], CompletableFuture<byte[]>> server = query -> {
                if (query.length == 0) return CompletableFuture.completedFuture(header);
                check(query.length == 68 && Arrays.equals(hash, Arrays.copyOf(query, 64)));
                int start = ByteBuffer.wrap(query).getInt(64) * 8192;
                return CompletableFuture.completedFuture(Arrays.copyOfRange(data, start, Math.min(data.length, start + 8192)));
            };
            rejects(sync.fetch(q -> CompletableFuture.completedFuture(new byte[67]), root));
            rejects(sync.fetch(q -> CompletableFuture.completedFuture(new byte[68]), root));
            rejects(sync.fetch(q -> CompletableFuture.completedFuture(
                    ByteBuffer.allocate(68).put(hash).putInt(GalRegistry.MAX_BYTES + 1).array()), root));
            rejects(sync.fetch(q -> CompletableFuture.completedFuture(q.length == 0 ? header : new byte[3]), root));
            data[10] ^= 1;
            rejects(sync.fetch(server, root));
            data[10] ^= 1;
            check(Files.notExists(file));
            sync.fetch(server, root).join();
            check(Arrays.equals(data, Files.readAllBytes(file)));
            String oldPin = System.setProperty(property, registry.digest());
            try {
                check(GalRegistrySync.preload(file).digest().equals(registry.digest()));
                System.setProperty(property, "bad-pin");
                try {
                    GalRegistrySync.preload(file);
                    throw new AssertionError("Accepted a different local manifest");
                } catch (IOException expected) {
                    check(Arrays.equals(data, Files.readAllBytes(file)));
                }
            } finally {
                if (oldPin == null) System.clearProperty(property);
                else System.setProperty(property, oldPin);
            }
            Files.write(file, new byte[]{1});
            rejects(sync.fetch(server, root));
            check(Arrays.equals(new byte[]{1}, Files.readAllBytes(file)));
            Files.delete(file);
            Files.delete(folder);
            try {
                Files.createSymbolicLink(folder, root);
            } catch (UnsupportedOperationException | IOException unavailable) {
                System.out.println("Symbolic links unavailable on this host");
            }
            if (Files.isSymbolicLink(folder)) {
                rejects(sync.fetch(server, root));
                check(Files.notExists(root.resolve("registry.tsv")));
            }
        } finally {
            if (!Files.isSymbolicLink(folder)) Files.deleteIfExists(file);
            Files.deleteIfExists(folder);
            Files.delete(root);
        }
        System.out.println("Registry sync OK");
    }
}
