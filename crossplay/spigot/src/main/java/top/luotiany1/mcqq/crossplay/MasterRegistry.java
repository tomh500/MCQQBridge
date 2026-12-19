package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;

/** Each plugin owns one complete batch. Readers can safely retain a snapshot off-thread. */
public final class MasterRegistry implements Listener {
    private final SpigotMaster plugin;
    private final Map<Plugin, GalRegistry> batches = new HashMap<>();
    private final Map<Player, String> digests = new HashMap<>();
    private final Map<Player, GalRegistry> proxyMatches = new HashMap<>();
    private final Map<Player, Integer> pageBudget = new HashMap<>();
    private volatile GalRegistry snapshot = new GalRegistry(Collections.emptyList());
    private volatile boolean exporting;

    MasterRegistry(SpigotMaster plugin) { this.plugin = plugin; }

    public GalRegistry snapshot() { return snapshot; }

    public void register(Plugin owner, GalRegistry batch) {
        if (!Bukkit.isPrimaryThread() || !owner.isEnabled()) throw new IllegalStateException("Inactive owner or wrong thread");
        String prefix = owner.getName().toLowerCase(Locale.ROOT) + ":";
        for (GalRegistry.Entry entry : batch.entries()) {
            if (!entry.id().startsWith(prefix)) throw new IllegalArgumentException("Expected namespace " + prefix);
        }
        replace(owner, batch);
    }

    private void replace(Plugin owner, GalRegistry batch) {
        List<GalRegistry.Entry> entries = new ArrayList<>(batch.entries());
        batches.forEach((other, data) -> {
            if (other != owner) entries.addAll(data.entries());
        });
        GalRegistry next = new GalRegistry(entries);
        if (batch.entries().isEmpty()) batches.remove(owner);
        else batches.put(owner, batch);
        snapshot = next;
    }

    @EventHandler public void onDisable(PluginDisableEvent event) {
        if (batches.containsKey(event.getPlugin())) replace(event.getPlugin(), new GalRegistry(Collections.emptyList()));
    }

    /** Diagnostic only. The peer controls its reply. */
    public boolean matches(Player player) { return snapshot.digest().equals(digests.get(player)); }

    public enum ClientRegistration { NO_REPORT, NATIVE_REPORTED, MANIFEST_MISMATCH, COMPATIBILITY_REPORTED, PROXY_NATIVE_REPORTED }

    /** Client-reported only. The Spigot wire format always uses vanilla carriers. */
    public ClientRegistration clientRegistration(Player player) {
        String digest = digests.get(player);
        if (digest == null) return ClientRegistration.NO_REPORT;
        if (GalRegistry.COMPATIBILITY.equals(digest)) return ClientRegistration.COMPATIBILITY_REPORTED;
        if (snapshot.digest().equals(digest)) return ClientRegistration.NATIVE_REPORTED;
        return proxyMatches.get(player) == snapshot ? ClientRegistration.PROXY_NATIVE_REPORTED
                : ClientRegistration.MANIFEST_MISMATCH;
    }
    void forget(Player player) {
        digests.remove(player);
        proxyMatches.remove(player);
        pageBudget.remove(player);
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        GalApi<Player> api = plugin.api();
        api.onRequest("mastergal:registry_page_v1", (player, request) -> {
            int left = pageBudget.getOrDefault(player, 0);
            if (left <= 0) return null;
            pageBudget.put(player, left - 1);
            return snapshot.page(request);
        });
        api.onReady(player -> {
            forget(player);
            pageBudget.put(player, 2 + GalRegistry.MAX_BYTES / GalPacket.MAX_PAYLOAD);
            if (!api.canRequest(player, GalRegistry.ACTION)) return;
            api.request(player, GalRegistry.ACTION, new byte[0]).thenAccept(data -> {
                if (data != null && data.length <= 64 && player.isOnline()) {
                    String digest = new String(data, StandardCharsets.US_ASCII);
                    if (GalRegistry.COMPATIBILITY.equals(digest) || digest.matches("[0-9a-f]{64}")) {
                        digests.put(player, digest);
                        if (clientRegistration(player) == ClientRegistration.MANIFEST_MISMATCH)
                            checkProxyScope(player, digest);
                    }
                }
            });
        });
        plugin.getCommand("masterregistry").setExecutor((sender, cmd, label, args) -> {
            if (args.length == 0) {
                sender.sendMessage("server=COMPATIBILITY wire=VANILLA entries=" + snapshot.entries().size() + " sha256=" + snapshot.digest());
                if (sender instanceof Player) report(sender, (Player) sender);
                return true;
            }
            if (args.length == 2 && "client".equalsIgnoreCase(args[0])) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) sender.sendMessage("Player offline");
                else report(sender, target);
                return true;
            }
            if (args.length != 1) return false;
            if ("export".equalsIgnoreCase(args[0])) {
                export(sender);
                return true;
            }
            if (!(sender instanceof Player)) return false;
            try {
                MasterProxy.Query query = MasterProxy.Query.valueOf(args[0].toUpperCase(Locale.ROOT));
                plugin.proxy().request((Player) sender, query).whenComplete((result, error) ->
                        sender.sendMessage(error == null ? result : "Proxy unavailable"));
            } catch (IllegalArgumentException invalid) {
                return false;
            } catch (IllegalStateException busy) {
                sender.sendMessage("Proxy unavailable");
            }
            return true;
        });
    }

    private void checkProxyScope(Player player, String digest) {
        GalRegistry current = snapshot;
        try {
            plugin.proxy().request(player, MasterProxy.Query.SCOPE).thenAccept(scope -> {
                // The digest object belongs to one handshake. Discard replies after reconnects or reloads.
                if (digests.get(player) == digest && current == snapshot
                        && (current.digest() + " " + digest).equals(scope)) {
                    proxyMatches.put(player, current);
                }
            });
        } catch (IllegalStateException unavailable) {
            // A missing or busy proxy leaves the exact backend mismatch in place.
        }
    }

    private void report(CommandSender sender, Player target) {
        sender.sendMessage("player=" + target.getName() + " registration=" + clientRegistration(target)
                + " wire=VANILLA client=" + digests.getOrDefault(target, "unavailable"));
    }

    private void export(CommandSender sender) {
        if (exporting) {
            sender.sendMessage("Export in progress");
            return;
        }
        Path dir = plugin.getDataFolder().toPath();
        GalRegistry current = snapshot;
        exporting = true;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            String message;
            try {
                Files.createDirectories(dir);
                Path temp = Files.createTempFile(dir, "registry-", ".tmp");
                try {
                    Files.write(temp, current.encode());
                    Files.move(temp, dir.resolve("registry.tsv"), StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(temp);
                }
                message = "registry.tsv sha256=" + current.digest();
            } catch (IOException error) {
                message = "Export failed: " + error.getMessage();
            } finally {
                exporting = false;
            }
            String result = message;
            if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(result));
        });
    }
}
