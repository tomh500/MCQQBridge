package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/** Proxy-wide bootstrap snapshot. No filesystem access on packet handlers. */
final class ProxyRegistry {
    static final String CHANNEL = "mcqq:proxy";
    static final String CONTROL = "mastergal:control_status";
    private final GalRegistry union;
    private final Map<String, String> backends;
    private final String summary;

    private ProxyRegistry(GalRegistry union, Map<String, String> digests) {
        this.union = union;
        this.backends = new TreeMap<>(digests);
        summary = union.entries().size() + " IDs, SHA-256 " + union.digest() + ", backends " + digests;
    }

    static Path config(Path folder, String name) {
        Path current = folder.resolve(name);
        Path previous = folder.resolveSibling("BungeeMasterGAL").resolve(name);
        return Files.notExists(current) && Files.isRegularFile(previous) ? previous : current;
    }

    static ProxyRegistry load(Path folder, Iterable<String> names) throws IOException {
        Map<String, GalRegistry.Entry> all = new TreeMap<>();
        Map<String, String> hashes = new TreeMap<>();
        for (GalRegistry.Entry entry : GalRegistry.load(config(folder, "registry.tsv")).entries()) {
            all.put(entry.id(), entry);
        }
        for (String backend : names) {
            if (backend.length() > 64 || !backend.matches("[A-Za-z0-9_-]+(?:[.][A-Za-z0-9_-]+)*")) continue;
            Path path = config(folder, "backends/" + backend + "/registry.tsv");
            if (Files.notExists(path)) continue;
            GalRegistry entries = GalRegistry.load(path);
            hashes.put(backend, entries.digest());
            for (GalRegistry.Entry entry : entries.entries()) {
                GalRegistry.Entry previous = all.putIfAbsent(entry.id(), entry);
                if (previous != null && (previous.kind() != entry.kind()
                        || !previous.carrier().equals(entry.carrier()))) {
                    throw new IOException("Conflicting registry ID " + entry.id() + " at " + backend);
                }
                if (all.size() > GalRegistry.MAX_ENTRIES) throw new IOException("Registry union too large");
            }
        }
        return new ProxyRegistry(new GalRegistry(all.values()), hashes);
    }

    String summary() {
        return summary;
    }

    /** Budget follows the player connection across backend switches and repeated HELLO frames. */
    static final class Transfer {
        private int remaining = 4 + GalRegistry.MAX_BYTES / GalPacket.MAX_PAYLOAD;

        synchronized byte[] reply(ProxyRegistry snapshot, String backend, GalPacket request) {
            byte[] page = null;
            if (remaining > 0 && snapshot != null && snapshot.backends.containsKey(backend)
                    && !snapshot.union.entries().isEmpty()) {
                remaining--;
                page = snapshot.union.page(request.payload);
            }
            return new GalPacket(page == null ? GalPacket.Kind.ERROR : GalPacket.Kind.RESPONSE,
                    request.id, request.action, page == null ? new byte[0] : page).encode();
        }
    }

    static String status(GalPacket packet, ProxyRegistry snapshot, String version,
                         String backend, int online, boolean controlEnabled) {
        if (packet.kind != GalPacket.Kind.REQUEST || packet.payload.length != 0) return null;
        String digest = snapshot == null ? null : snapshot.union.digest();
        switch (packet.action) {
            case "mastergal:registry_digest": return digest;
            case "mastergal:registry_scope":
                if (snapshot == null || !snapshot.backends.containsKey(backend)) return null;
                return snapshot.backends.get(backend) + " " + digest;
            case "mastergal:proxy_status":
                return "version=" + version + "\nbackend=" + backend + "\nonline=" + online
                        + "\nregistry=" + (digest == null ? "unavailable" : digest);
            case CONTROL: return controlEnabled ? "C++ Master check in progress." : "C++ Master connection is disabled.";
            default: return null;
        }
    }

    static byte[] reply(GalPacket request, String result) {
        byte[] payload = result == null ? new byte[0] : result.getBytes(StandardCharsets.UTF_8);
        boolean error = result == null || payload.length > GalPacket.MAX_PAYLOAD;
        return new GalPacket(error ? GalPacket.Kind.ERROR : GalPacket.Kind.RESPONSE,
                request.id, request.action, error ? new byte[0] : payload).encode();
    }
}
