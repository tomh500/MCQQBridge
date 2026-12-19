package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public final class ProxyRegistryTest {
    private static final byte[] EMPTY = new byte[0];

    public static void main(String[] args) throws IOException {
        Path root = Files.createTempDirectory("mastergal-proxy-registry");
        Path old = root.resolve("BungeeMasterGAL");
        Path current = root.resolve("BungeeMaster");
        Path backend = current.resolve("backends/survival");
        Path legacyFile = old.resolve("registry.tsv");
        Path currentFile = current.resolve("registry.tsv");
        Path backendFile = backend.resolve("registry.tsv");
        List<String> servers = Arrays.asList("survival", "lobby");
        try {
            Files.createDirectories(old);
            Files.createDirectories(backend);
            byte[] block = "BLOCK\tdemo:rock\tminecraft:stone\n".getBytes(StandardCharsets.US_ASCII);
            byte[] item = "ITEM\tdemo:part\tminecraft:paper\n".getBytes(StandardCharsets.US_ASCII);
            Files.write(legacyFile, block);
            check(ProxyRegistry.config(current, "registry.tsv").equals(legacyFile));
            Files.write(currentFile, item);
            check(ProxyRegistry.config(current, "registry.tsv").equals(currentFile));
            Files.write(backendFile, block);
            ProxyRegistry snapshot = ProxyRegistry.load(current, servers);
            check(snapshot.summary().contains("survival=" + GalRegistry.parse(block).digest()));
            GalPacket probe = new GalPacket(GalPacket.Kind.REQUEST, 11, "mastergal:registry_digest", EMPTY);
            String digest = ProxyRegistry.status(probe, snapshot, "test", "survival", 3, false);
            check(digest.equals(new GalRegistry(Arrays.asList(GalRegistry.parse(block).entries().get(0),
                    GalRegistry.parse(item).entries().get(0))).digest()));
            GalPacket result = GalPacket.decode(ProxyRegistry.reply(probe, digest));
            check(result.kind == GalPacket.Kind.RESPONSE && result.id == probe.id && result.action.equals(probe.action));
            check(digest.equals(new String(result.payload, StandardCharsets.UTF_8)));
            check(ProxyRegistry.status(probe, null, "test", "survival", 3, false) == null);
            check(ProxyRegistry.status(result, snapshot, "test", "survival", 3, true) == null);
            GalPacket bad = new GalPacket(GalPacket.Kind.REQUEST, 12, "mastergal:proxy_status", new byte[]{1});
            check(ProxyRegistry.status(bad, snapshot, "test", "survival", 3, false) == null);
            check(GalPacket.decode(ProxyRegistry.reply(bad, null)).kind == GalPacket.Kind.ERROR);
            Files.write(backendFile, item);
            check(ProxyRegistry.load(current, servers).summary().startsWith("1 IDs"));
            Files.write(backendFile, "ITEM\tdemo:part\tminecraft:stick\n".getBytes(StandardCharsets.US_ASCII));
            try {
                ProxyRegistry.load(current, servers);
                throw new AssertionError("conflicting carrier accepted");
            } catch (IOException expected) {
                check(expected.getMessage().contains("demo:part"));
            }
        } finally {
            for (Path path : Arrays.asList(legacyFile, currentFile, backendFile, backend,
                    backend.getParent(), current, old, root)) Files.deleteIfExists(path);
        }
        System.out.println("PASS proxy registry, migration, conflict and RPC checks");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
