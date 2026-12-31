package top.luotiany1.galdemo;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import top.luotiany1.mcqq.crossplay.GalProgram;
import top.luotiany1.mcqq.crossplay.SpigotMaster;

/** Opt-in operator probe for the real client/overlay event round trip. */
final class OverlayDemo {
    private final JavaPlugin owner;
    private final SpigotMaster master;
    private final Map<UUID, Pending> pending = new HashMap<>();
    private static final class Pending {
        final Player player;
        final String expected;
        final long deadline = System.nanoTime() + 30000000000L;
        Pending(Player player, String expected) { this.player = player; this.expected = expected; }
    }
    OverlayDemo(JavaPlugin owner, SpigotMaster master) {
        this.owner = owner;
        this.master = master;
        if (master.programs().enabled()) {
            try (InputStream input = OverlayDemo.class.getResourceAsStream("OverlayStatus.class")) {
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[1024];
                for (int count; (count = input.read(buffer)) != -1;) bytes.write(buffer, 0, count);
                GalProgram display = master.programs().registerBatch(owner,
                        Collections.singletonMap("overlay_status", bytes.toByteArray()), OverlayDemo::allowed).get(0);
                owner.getServer().getScheduler().runTaskTimer(owner, () -> {
                    for (Player player : owner.getServer().getOnlinePlayers())
                        if (allowed(player)) master.programs().update(player, display, 7);
                    pending.values().removeIf(p -> !p.player.isOnline() || System.nanoTime() - p.deadline >= 0);
                }, 20, 20);
            } catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
        }
        master.api().onEvent("galclient:overlay_result_v1", (player, bytes) -> {
            Pending request = pending.get(player.getUniqueId());
            if (!allowed(player) || request == null || request.player != player || bytes.length > 512
                    || System.nanoTime() - request.deadline >= 0) return;
            // The C++ serializer emits this fixed, key-sorted response for the single declared button.
            if (!request.expected.equals(new String(bytes, StandardCharsets.UTF_8))) return;
            pending.remove(player.getUniqueId());
            owner.getLogger().info("OVERLAY_BUTTON_OK player=" + player.getName());
            player.sendMessage("Overlay 按钮事件已由服务端确认。");
        });
    }
    static boolean allowed(Player player) { return player.isOnline() && player.hasPermission("galdemo.overlay"); }
    void open(Player player) {
        if (!allowed(player)) { player.sendMessage("需要 galdemo.overlay 权限。"); return; }
        String id = UUID.randomUUID().toString();
        String expected = "{\"control\":\"confirm\",\"id\":\"" + id + "\"}";
        String json = "{\"id\":\"" + id + "\",\"title\":\"原版事件与 C++ Overlay 联调\","
                + "\"width\":520,\"height\":180,\"ttl_ms\":30000,\"interactive\":true,\"items\":["
                + "{\"type\":\"text\",\"text\":\"已收到服务端事件。点击按钮验证回传。\",\"x\":12,\"y\":40,\"width\":490,\"height\":28},"
                + "{\"type\":\"button\",\"id\":\"confirm\",\"text\":\"确认回传\",\"x\":12,\"y\":95,\"width\":220,\"height\":36}]}";
        pending.put(player.getUniqueId(), new Pending(player, expected));
        if (!master.api().sendEvent(player, "galclient:overlay_v1", json.getBytes(StandardCharsets.UTF_8))) {
            pending.remove(player.getUniqueId());
            player.sendMessage("当前客户端未协商 Overlay 事件。");
        } else owner.getLogger().info("OVERLAY_EVENT_SENT player=" + player.getName());
    }
}

final class OverlayStatus {
    public static String display() { return "MAX 10\nLE 10 00FFFF 原版事件"; }
}
