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
        Path dotted = current.resolve("backends/survival.2/registry.tsv");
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
            GalPacket scope = new GalPacket(GalPacket.Kind.REQUEST, 14, "mastergal:registry_scope", EMPTY);
            check((GalRegistry.parse(block).digest() + " " + digest).equals(
                    ProxyRegistry.status(scope, snapshot, "test", "survival", 3, false)));
            check(ProxyRegistry.status(scope, snapshot, "test", "lobby", 3, false) == null);
            check(ProxyRegistry.status(scope, null, "test", "survival", 3, false) == null);
            ProxyRegistry.Transfer transfer = new ProxyRegistry.Transfer();
            GalPacket header = new GalPacket(GalPacket.Kind.REQUEST, 15, GalRegistrySync.ACTION, EMPTY);
            check(GalPacket.decode(transfer.reply(snapshot, "lobby", header)).kind == GalPacket.Kind.ERROR);
            check(GalPacket.decode(transfer.reply(null, "survival", header)).kind == GalPacket.Kind.ERROR);
            GalPacket metadata = GalPacket.decode(transfer.reply(snapshot, "survival", header));
            check(metadata.kind == GalPacket.Kind.RESPONSE && metadata.id == header.id);
            check(digest.equals(new String(metadata.payload, 0, 64, StandardCharsets.US_ASCII)));
            byte[] page = java.nio.ByteBuffer.allocate(68).put(digest.getBytes(StandardCharsets.US_ASCII)).putInt(0).array();
            GalPacket query = new GalPacket(GalPacket.Kind.REQUEST, 16, GalRegistrySync.ACTION, page);
            GalPacket response = GalPacket.decode(transfer.reply(snapshot, "survival", query));
            check(response.payload.length == java.nio.ByteBuffer.wrap(metadata.payload).getInt(64));
            check(GalRegistry.parse(response.payload).digest().equals(digest));
            page[0] ^= 1;
            check(GalPacket.decode(transfer.reply(snapshot, "survival", query)).kind == GalPacket.Kind.ERROR);
            for (int i = 0; i < 65; i++)
                check(GalPacket.decode(transfer.reply(snapshot, "survival", header)).kind == GalPacket.Kind.RESPONSE);
            check(GalPacket.decode(transfer.reply(snapshot, "survival", header)).kind == GalPacket.Kind.ERROR);
            check(digest.equals(new GalRegistry(Arrays.asList(GalRegistry.parse(block).entries().get(0),
                    GalRegistry.parse(item).entries().get(0))).digest()));
            GalPacket result = GalPacket.decode(ProxyRegistry.reply(probe, digest));
            check(result.kind == GalPacket.Kind.RESPONSE && result.id == probe.id && result.action.equals(probe.action));
            check(digest.equals(new String(result.payload, StandardCharsets.UTF_8)));
            check(ProxyRegistry.status(probe, null, "test", "survival", 3, false) == null);
            GalPacket status = new GalPacket(GalPacket.Kind.REQUEST, 12, "mastergal:proxy_status", EMPTY);
            check(ProxyRegistry.status(status, snapshot, "test", "survival", 3, false)
                    .equals("version=test\nbackend=survival\nonline=3\nregistry=" + digest));
            check(ProxyRegistry.status(status, null, "test", "survival", 3, false).endsWith("registry=unavailable"));
            check(ProxyRegistry.status(result, snapshot, "test", "survival", 3, true) == null);
            GalPacket bad = new GalPacket(GalPacket.Kind.REQUEST, 12, "mastergal:proxy_status", new byte[]{1});
            check(ProxyRegistry.status(bad, snapshot, "test", "survival", 3, false) == null);
            check(GalPacket.decode(ProxyRegistry.reply(bad, null)).kind == GalPacket.Kind.ERROR);
            Files.write(backendFile, item);
            check(ProxyRegistry.load(current, servers).summary().startsWith("1 IDs"));
            Files.createDirectories(dotted.getParent());
            Files.write(dotted, "BLOCK\tdemo:part\tminecraft:paper\n".getBytes(StandardCharsets.US_ASCII));
            try {
                ProxyRegistry.load(current, Arrays.asList("survival", "survival.2"));
                throw new AssertionError("conflicting kind on dotted backend accepted");
            } catch (IOException expected) {
                check(expected.getMessage().contains("demo:part") && expected.getMessage().contains("survival.2"));
            }
            Files.write(dotted, block);
            check(digest.equals(ProxyRegistry.status(probe,
                    ProxyRegistry.load(current, Arrays.asList("survival.2", "survival")), "test", "survival", 3, false)));
            check(ProxyRegistry.load(current, Arrays.asList(".", "..", "../survival.2", "survival.2/../survival.2"))
                    .summary().endsWith("backends {}"));
            Files.write(backendFile, "ITEM\tdemo:part\tminecraft:stick\n".getBytes(StandardCharsets.US_ASCII));
            try {
                ProxyRegistry.load(current, servers);
                throw new AssertionError("conflicting carrier accepted");
            } catch (IOException expected) {
                check(expected.getMessage().contains("demo:part"));
            }
        } finally {
            for (Path path : Arrays.asList(legacyFile, currentFile, backendFile, backend, dotted, dotted.getParent(),
                    backend.getParent(), current, old, root)) Files.deleteIfExists(path);
        }
        System.out.println("PASS proxy registry, migration, conflict and RPC checks");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
