package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;

/** Register on enable. The peer explicitly fetches an offered program after local consent. */
public final class GalPrograms implements Listener {
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Map<String, GalDisplayBatch> batches = new LinkedHashMap<>();
    private final Set<String> grouped = new HashSet<>();
    private final GalApi<Player> api;
    private boolean enabled;
    private static final class Entry {
        final Plugin owner;
        final GalProgram code;
        final Predicate<Player> allowed;
        final Set<UUID> offered = new HashSet<>(), active = new HashSet<>();
        Entry(Plugin owner, GalProgram code, Predicate<Player> allowed) {
            this.owner = owner;
            this.code = code;
            this.allowed = allowed;
        }
        boolean eligible(Player player) {
            return owner.isEnabled() && player.isOnline() && allowed.test(player);
        }
    }

    GalPrograms(GalApi<Player> api) { this.api = api; }
    void enable() {
        enabled = true;
        api.onReady(player -> {
            forget(player);
            for (GalDisplayBatch batch : batches.values()) {
                Entry first = entries.get(batch.programs.get(0).id);
                if (first.eligible(player) && api.canSendEvent(player, GalProgram.STATE)) {
                    first.offered.add(player.getUniqueId());
                    if (!api.sendEvent(player, GalDisplayBatch.OFFER, ascii(batch.offer()))) forget(first, player);
                }
            }
            for (Entry e : entries.values()) {
                if (grouped.contains(e.code.id)) continue;
                if (e.eligible(player) && api.canSendEvent(player, GalProgram.STATE)) {
                    e.offered.add(player.getUniqueId());
                    if (!api.sendEvent(player, GalProgram.OFFER, ascii(e.code.manifest()))) forget(e, player);
                }
            }
        });
        api.onRequest(GalDisplayBatch.FETCH, (player, data) -> {
            if (data.length < 66 || data.length > 67) return null;
            String query = new String(data, StandardCharsets.US_ASCII);
            if (!query.matches("[0-9a-f]{64}[|][0-9]{1,2}")) return null;
            GalDisplayBatch batch = batches.get(query.substring(0, 64));
            if (batch == null) return null;
            Entry first = entries.get(batch.programs.get(0).id);
            int index = Integer.parseInt(query.substring(65));
            return first.offered.contains(player.getUniqueId()) && first.eligible(player)
                    && index < batch.programs.size() ? batch.part(index) : null;
        });
        api.onEvent(GalDisplayBatch.ACCEPT, (player, data) -> {
            if (data.length < 64 || data.length > 120) return;
            String token = new String(data, StandardCharsets.US_ASCII);
            GalDisplayBatch batch = batches.get(token.substring(token.length() - 64));
            if (batch == null || !batch.token.equals(token)) return;
            Entry first = entries.get(batch.programs.get(0).id);
            if (!first.eligible(player) || !first.offered.remove(player.getUniqueId())) return;
            for (GalProgram program : batch.programs) entries.get(program.id).active.add(player.getUniqueId());
        });
        api.onRequest(GalProgram.FETCH, (player, data) -> {
            Entry e = lookup(data);
            if (e == null || grouped.contains(e.code.id) || !e.eligible(player) || !e.offered.remove(player.getUniqueId())) return null;
            e.active.add(player.getUniqueId());
            return e.code.bytes();
        });
        api.onEvent(GalProgram.STOP, (player, data) -> {
            Entry e = lookup(data);
            if (e != null) forget(e, player);
        });
    }

    public boolean enabled() { return enabled; }
    public void register(Plugin owner, GalProgram program, Predicate<Player> allowed) {
        if (!enabled) return;
        if (!program.id.startsWith(owner.getName().toLowerCase(Locale.ROOT) + ":")
                || entries.size() - grouped.size() >= 4 || entries.containsKey(program.id))
            throw new IllegalArgumentException("Invalid, duplicate or excess extension");
        entries.put(program.id, new Entry(owner, program, Objects.requireNonNull(allowed)));
    }
    /** One ordered batch per plugin. Keys are local display IDs. */
    public List<GalProgram> registerBatch(Plugin owner, Map<String, byte[]> declarations, Predicate<Player> allowed) {
        if (!enabled) return Collections.emptyList();
        Objects.requireNonNull(allowed);
        String namespace = owner.getName().toLowerCase(Locale.ROOT);
        if (batches.size() >= 4 || batches.values().stream().anyMatch(b -> b.token.startsWith(namespace + "|")))
            throw new IllegalArgumentException("Duplicate or excess display batch");
        GalDisplayBatch batch = new GalDisplayBatch(namespace, declarations);
        for (GalProgram program : batch.programs)
            if (entries.containsKey(program.id)) throw new IllegalArgumentException("Duplicate display ID");
        for (GalProgram program : batch.programs) {
            entries.put(program.id, new Entry(owner, program, allowed));
            grouped.add(program.id);
        }
        batches.put(batch.token.substring(batch.token.length() - 64), batch);
        return batch.programs;
    }
    public boolean update(Player player, GalProgram program, int value) {
        Entry e = entries.get(program.id);
        if (e == null || e.code != program || !e.active.contains(player.getUniqueId())) return false;
        if (value < -1 || value > program.maximum) throw new IllegalArgumentException("State out of range");
        if (!e.eligible(player)) { forget(e, player); return false; }
        return api.sendEvent(player, GalProgram.STATE, ascii(program.digest + "|" + value));
    }
    private Entry lookup(byte[] data) {
        if (data.length > 132) return null;
        String text = new String(data, StandardCharsets.US_ASCII);
        int at = text.indexOf('|');
        Entry e = at < 0 ? null : entries.get(text.substring(0, at));
        return e != null && text.equals(e.code.manifest()) ? e : null;
    }
    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }
    void forget(Player p) { for (Entry e : entries.values()) forget(e, p); }
    private void forget(Entry e, Player p) {
        e.offered.remove(p.getUniqueId());
        e.active.remove(p.getUniqueId());
    }
    @EventHandler public void disable(PluginDisableEvent event) {
        entries.values().removeIf(e -> e.owner == event.getPlugin());
        grouped.retainAll(entries.keySet());
        batches.values().removeIf(b -> !grouped.contains(b.programs.get(0).id));
    }
}
