package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/** Read-only proxy diagnostics, carried over the current backend session. */
public final class MasterProxy {
    private static final String CHANNEL = "mcqq:proxy";
    public enum Query {
        PROXY("mastergal:proxy_status"), CONTROL("mastergal:control_status"), DIGEST("mastergal:registry_digest"),
        SCOPE("mastergal:registry_scope");
        final String action;
        Query(String action) { this.action = action; }
    }

    private final SpigotMaster plugin;
    private final Map<Integer, Pending> requests = new HashMap<>();
    private int sequence;

    private static final class Pending {
        final Player player;
        final Query query;
        final CompletableFuture<String> future = new CompletableFuture<>();
        BukkitTask timeout;
        Pending(Player player, Query query) { this.player = player; this.query = query; }
    }

    MasterProxy(SpigotMaster plugin) { this.plugin = plugin; }

    void enable() {
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, CHANNEL, (channel, player, data) -> {
            GalPacket packet = GalPacket.decode(data);
            if (packet == null || (packet.kind != GalPacket.Kind.RESPONSE && packet.kind != GalPacket.Kind.ERROR)) return;
            Pending pending = requests.get(packet.id);
            if (pending == null || pending.player != player || !pending.query.action.equals(packet.action)) return;
            requests.remove(packet.id);
            pending.timeout.cancel();
            if (packet.kind == GalPacket.Kind.RESPONSE) pending.future.complete(new String(packet.payload, StandardCharsets.UTF_8));
            else pending.future.completeExceptionally(new IllegalStateException("Proxy rejected query"));
        });
    }

    public CompletableFuture<String> request(Player player, Query query) {
        if (!Bukkit.isPrimaryThread() || !plugin.isEnabled() || !player.isOnline() || requests.size() >= 64) {
            throw new IllegalStateException("Proxy unavailable");
        }
        do { sequence++; } while (sequence == 0 || requests.containsKey(sequence));
        int id = sequence;
        Pending pending = new Pending(player, query);
        pending.timeout = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (requests.remove(id, pending)) pending.future.completeExceptionally(new TimeoutException());
        }, 100L);
        requests.put(id, pending);
        try {
            player.sendPluginMessage(plugin, CHANNEL,
                    new GalPacket(GalPacket.Kind.REQUEST, id, query.action, new byte[0]).encode());
        } catch (RuntimeException error) {
            requests.remove(id);
            pending.timeout.cancel();
            pending.future.completeExceptionally(error);
        }
        return pending.future;
    }

    void close(Player player) {
        for (Integer id : new ArrayList<>(requests.keySet())) {
            Pending pending = requests.get(id);
            if (pending != null && (player == null || pending.player == player)) {
                requests.remove(id);
                pending.timeout.cancel();
                pending.future.cancel(false);
            }
        }
    }
}
