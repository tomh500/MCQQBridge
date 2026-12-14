package top.luotiany1.mcqq.crossplay;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Client-owned consent, scoped to the connected address, program name, ABI and source hash. */
public final class GalTrust<P> {
    private final GalApi<P> api;
    private final Map<String, Slot> slots = new LinkedHashMap<>();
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
    }

    public void clear() {
        slots.clear();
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
        if (p != peer || slots.size() >= 4 || bytes.length > 130 || !api.canRequest(p, GalProgram.FETCH)) return;
        String text = new String(bytes, StandardCharsets.US_ASCII);
        if (!text.matches("[a-z0-9_]{1,32}:[a-z0-9_]{1,32}\\|[0-9a-f]{64}")) return;
        String id = text.substring(0, text.indexOf('|'));
        if (slots.containsKey(id)) return;
        Slot slot = new Slot(text);
        slots.put(id, slot);
        String saved = decisions.getProperty(key(text));
        if ("yes".equals(saved)) apply(text, true, false);
        if ("no".equals(saved)) apply(text, false, false);
    }
    public String pending() {
        for (Slot slot : slots.values()) if (slot.pending) return slot.offer;
        return null;
    }
    public boolean hasOffers() { return !slots.isEmpty(); }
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
        for (Slot slot : slots.values()) {
            saved &= remember(key(slot.offer), null);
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
