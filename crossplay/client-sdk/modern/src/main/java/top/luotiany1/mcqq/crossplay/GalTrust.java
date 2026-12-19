package top.luotiany1.mcqq.crossplay;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Client-owned consent, scoped to the connected address, program name, ABI and source hash. */
public final class GalTrust<P> {
    private final GalApi<P> api;
    private final Map<String, Slot> slots = new LinkedHashMap<>();
    private final Map<String, GalDisplayBatch> batches = new LinkedHashMap<>();
    private final Set<String> seen = new HashSet<>();
    private final Set<String> approved = new HashSet<>();
    private int session;
    private int singles;
    private final Properties decisions = new Properties();
    private Path file;
    private String address;
    private P peer;
    private static final class Slot {
        final String offer;
        GalProgram program;
        boolean pending = true;
        int value = -1;
        long updated;
        Slot(String offer) { this.offer = offer; }
    }

    public GalTrust(GalApi<P> api) {
        this.api = api;
        api.onEvent(GalProgram.OFFER, this::offer);
        api.onEvent(GalProgram.STATE, this::state);
        api.onEvent(GalDisplayBatch.OFFER, this::batch);
    }

    public void clear() {
        slots.clear();
        session++;
        singles = 0;
        batches.clear();
        seen.clear();
        approved.clear();
        decisions.clear();
        peer = null;
        address = null;
        file = null;
    }
    public void begin(P peer, String address, Path file) {
        clear();
        if (address == null || !address.matches("[a-zA-Z0-9._:\\[\\]-]{1,255}")) return;
        this.peer = peer;
        this.address = address;
        this.file = file;
        try {
            if (Files.isRegularFile(file) && Files.size(file) <= 65536) {
                try (InputStream stream = Files.newInputStream(file)) { decisions.load(stream); }
            }
        } catch (IOException | IllegalArgumentException ignored) { decisions.clear(); }
    }
    public String address() { return address; }
    private String key(String offer) { return GalProgram.hash(address + "\n" + offer); }
    private boolean remember(String key, String decision) {
        if (decision == null) decisions.remove(key);
        else if (decisions.size() < 384 || decisions.containsKey(key)) decisions.setProperty(key, decision);
        else return false;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(), "mastergal", ".tmp");
            try {
                try (OutputStream out = Files.newOutputStream(tmp)) { decisions.store(out, "MasterGAL display permissions"); }
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(tmp); }
            return true;
        } catch (IOException ignored) { return false; }
    }

    private void offer(P p, byte[] bytes) {
        if (peer == null || p != peer || singles >= 4 || bytes.length > 130 || !api.canRequest(p, GalProgram.FETCH)) return;
        String text = new String(bytes, StandardCharsets.US_ASCII);
        if (!text.matches("[a-z0-9_]{1,32}:[a-z0-9_]{1,32}\\|[0-9a-f]{64}")) return;
        String id = text.substring(0, text.indexOf('|'));
        if (slots.containsKey(id)) return;
        Slot slot = new Slot(text);
        slots.put(id, slot);
        singles++;
        String saved = decisions.getProperty(key(text));
        if ("yes".equals(saved)) apply(text, true, false);
        if ("no".equals(saved)) apply(text, false, false);
    }
    public String pending() {
        for (Slot slot : slots.values()) if (slot.pending) return slot.offer;
        return null;
    }
    public boolean hasOffers() { return !slots.isEmpty() || !batches.isEmpty(); }
    private void batch(P p, byte[] bytes) {
        if (peer == null || p != peer || seen.size() >= 4 || bytes.length > 1200 || !api.canRequest(p, GalDisplayBatch.FETCH)) return;
        String offer = new String(bytes, StandardCharsets.US_ASCII);
        String[] f = offer.split("[|]", -1);
        if (f.length < 5 || f.length > 4 + GalDisplayBatch.LIMIT || !f[0].matches("[a-z0-9_]{1,32}")
                || !f[1].equals(Integer.toString(f.length - 4)) || !f[2].matches("[1-9][0-9]{0,5}")
                || !f[3].matches("[a-f0-9]{64}") || !seen.add(f[0])) return;
        for (int i = 4; i < f.length; i++) if (!f[i].matches("[a-z0-9_]{1,32}")) return;
        int generation = session;
        Map<String, byte[]> parts = new LinkedHashMap<>();
        java.util.concurrent.CompletableFuture<Void> chain = java.util.concurrent.CompletableFuture.completedFuture(null);
        for (int i = 4; i < f.length; i++) {
            int index = i;
            chain = chain.thenCompose(n -> {
                if (generation != session) throw new IllegalStateException("Closed session");
                return api.request(p, GalDisplayBatch.FETCH,
                        (f[3] + "|" + (index - 4)).getBytes(StandardCharsets.US_ASCII));
            }).thenAccept(part -> {
                if (part == null || part.length > GalDisplayClass.MAX_BYTES || parts.put(f[index], part.clone()) != null)
                    throw new IllegalArgumentException("Invalid display class");
            });
        }
        chain.thenRun(() -> {
            if (generation != session) return;
            GalDisplayBatch batch = new GalDisplayBatch(f[0], parts);
            if (!batch.offer().equals(offer)) return;
            batches.put(batch.token, batch);
            String saved = decisions.getProperty(key(batch.token));
            if (saved != null) decideBatch(batch.token, "yes".equals(saved), false);
        });
    }
    public String batchOffer() {
        for (String token : batches.keySet()) if (!approved.contains(token)) return token;
        return null;
    }
    public List<String> batchClasses(String token) {
        List<String> names = new ArrayList<>();
        GalDisplayBatch batch = batches.get(token);
        if (batch != null) for (GalDisplayClass cls : batch.classes) names.add(cls.name);
        return names;
    }
    public String batchListing(String token, int index) {
        GalDisplayBatch batch = batches.get(token);
        return batch == null || index < 0 || index >= batch.classes.size() ? "" : batch.classes.get(index).listing;
    }
    public boolean decideBatch(String token, boolean yes, boolean save) {
        GalDisplayBatch batch = batches.get(token);
        if (batch == null || approved.contains(token)) return false;
        if (!yes) {
            batches.remove(token);
            return true;
        }
        for (GalProgram program : batch.programs) if (slots.containsKey(program.id)) return false;
        if (!api.sendEvent(peer, GalDisplayBatch.ACCEPT, token.getBytes(StandardCharsets.US_ASCII))) return false;
        approved.add(token);
        for (GalProgram program : batch.programs) {
            Slot slot = new Slot(program.manifest());
            slot.pending = false;
            slot.program = program;
            slots.put(program.id, slot);
        }
        return !save || remember(key(token), "yes");
    }
    public boolean decide(String offer, boolean allow, boolean save) {
        if (offer == null || !offer.equals(pending())) return false;
        return apply(offer, allow, save);
    }
    private boolean apply(String offer, boolean allow, boolean save) {
        String id = offer.substring(0, offer.indexOf('|'));
        Slot slot = slots.get(id);
        slot.pending = false;
        boolean persisted = !save || remember(key(offer), allow ? "yes" : "no");
        if (!allow) {
            api.sendEvent(peer, GalProgram.STOP, offer.getBytes(StandardCharsets.US_ASCII));
            return persisted;
        }
        api.request(peer, GalProgram.FETCH, offer.getBytes(StandardCharsets.US_ASCII)).whenComplete((bytes, error) -> {
            if (slots.get(id) != slot || error != null || bytes == null || bytes.length > 3072) return;
            try {
                GalProgram code = new GalProgram(id, new String(bytes, StandardCharsets.UTF_8));
                if (code.manifest().equals(offer)) slot.program = code;
            } catch (IllegalArgumentException invalid) { /* Keep ordinary HUD. */ }
        });
        return persisted;
    }
    public boolean revoke() {
        boolean saved = true;
        for (String token : batches.keySet()) saved &= remember(key(token), null);
        for (Slot slot : slots.values()) {
            if (decisions.containsKey(key(slot.offer))) saved &= remember(key(slot.offer), null);
            api.sendEvent(peer, GalProgram.STOP, slot.offer.getBytes(StandardCharsets.US_ASCII));
        }
        clear();
        return saved;
    }
    private void state(P p, byte[] bytes) {
        if (p != peer || bytes.length > 70) return;
        String text = new String(bytes, StandardCharsets.US_ASCII);
        if (!text.matches("[0-9a-f]{64}\\|(-1|[0-9]{1,5})")) return;
        for (Slot slot : slots.values()) {
            if (slot.program == null || !text.startsWith(slot.program.digest)) continue;
            int value = Integer.parseInt(text.substring(65));
            slot.value = value <= slot.program.maximum ? value : -1;
            slot.updated = System.nanoTime();
        }
    }
    public void draw(GalProgram.Canvas canvas) {
        for (Slot slot : slots.values()) {
            if (slot.program != null && slot.value >= 0 && System.nanoTime() - slot.updated < 3000000000L)
                slot.program.run(slot.value, canvas);
        }
    }
}
