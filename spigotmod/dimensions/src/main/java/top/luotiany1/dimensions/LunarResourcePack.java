package top.luotiany1.dimensions;

import java.net.URI;
import java.util.HexFormat;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import top.luotiany1.mcqq.crossplay.SpigotMasterGAL;

/** Requests the Java resource pack while leaving Floodgate players on the Bedrock pack path. */
final class LunarResourcePack implements Listener {
    private static final UUID PACK_ID = UUID.fromString("b5884da4-340c-4585-9920-fccfeab1ad98");
    private final JavaPlugin plugin;
    private final SpigotMasterGAL master;
    private final String url;
    private final byte[] sha1;
    private final boolean required;

    private LunarResourcePack(JavaPlugin plugin, SpigotMasterGAL master, String url, byte[] sha1, boolean required) {
        this.plugin = plugin;
        this.master = master;
        this.url = url;
        this.sha1 = sha1;
        this.required = required;
    }

    static boolean register(JavaPlugin plugin, SpigotMasterGAL master) {
        plugin.saveDefaultConfig();
        var config = plugin.getConfig();
        if (config.getBoolean("resource-pack.bundled", false)) {
            plugin.getLogger().info("Using server-provided combined Java pack.");
            return true;
        }
        String location = config.getString("resource-pack.url", "").strip();
        if (location.isEmpty()) {
            return false;
        }
        try {
            URI uri = URI.create(location);
            byte[] digest = HexFormat.of().parseHex(config.getString("resource-pack.sha1", "").strip());
            if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) {
                throw new IllegalArgumentException();
            }
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null || digest.length != 20) {
                throw new IllegalArgumentException();
            }
            var listener = new LunarResourcePack(plugin, master, uri.toASCIIString(), digest,
                    config.getBoolean("resource-pack.required", false));
            Bukkit.getPluginManager().registerEvents(listener, plugin);
            plugin.getLogger().info("Lunar Java resource pack is configured.");
            return true;
        } catch (IllegalArgumentException invalid) {
            plugin.getLogger().warning("Set resource-pack.url to an HTTP(S) pack and resource-pack.sha1 to its 40-digit digest.");
            return false;
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        var player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline() && player.hasPermission(SpaceAccess.USE) && !master.supportsBedrockForms(player)) {
                player.addResourcePack(PACK_ID, url, sha1, "圣旮旯月面材料与设备贴图", required);
            }
        }, 20L);
    }
}
