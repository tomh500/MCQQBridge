package top.luotiany1.galdemo;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import top.luotiany1.mcqq.crossplay.GalApi;
import top.luotiany1.mcqq.crossplay.GalMenu;
import top.luotiany1.mcqq.crossplay.SpigotMaster;

public final class ExpeditionDemo extends JavaPlugin {
    private static final String NAMESPACE = "galdemo";
    private static final String CLIENT = "client";
    private static final String SERVER = "server";
    private static final String ACCESS = "galdemo.use";
    private static final String CLIENT_INFO = "mastergal:client_info";
    private static final byte[] EMPTY = new byte[0];

    private final Map<UUID, Set<UUID>> visits = new HashMap<>();
    private SpigotMaster master;
    private GalApi<Player> gal;
    private OverlayDemo overlay;

    @Override
    public void onEnable() {
        master = (SpigotMaster) Objects.requireNonNull(
                getServer().getPluginManager().getPlugin("SpigotMaster"));
        gal = master.api();
        overlay = new OverlayDemo(this, master);
        getServer().getPluginManager().registerEvents(new ExpeditionInventory(), this);
        gal.onReady(player -> {
            if (isEnabled() && canUse(player)) {
                sendStatus(player);
            }
        });
        gal.onRequest("galdemo:status", (player, payload) ->
                isEnabled() && canUse(player) && payload.length == 0
                        ? new byte[] {1, (byte) (checkedIn(player) ? 1 : 0)}
                        : null);
        master.listenForEvent(NAMESPACE, CLIENT, "OpenGuide", (player, data) -> {
            if (isEnabled() && canUse(player) && validVersion(data)) {
                openGuide(player);
            }
        });
        master.listenForEvent(NAMESPACE, CLIENT, "CheckIn", (player, data) -> {
            if (isEnabled() && canUse(player) && validVersion(data)
                    && player.getWorld().getUID().toString().equals(data.get("worldId"))) {
                checkIn(player);
            }
        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("此命令由玩家在游戏内执行。");
            return true;
        }
        Player player = (Player) sender;
        if (args.length == 1 && "overlay".equalsIgnoreCase(args[0])) {
            overlay.open(player);
            return true;
        }
        if (!canUse(player)) {
            player.sendMessage("你没有使用探险手册的权限。");
            return true;
        }
        if (args.length == 0) {
            openGuide(player);
            return true;
        }
        if (args.length == 1 && "inspect".equalsIgnoreCase(args[0])) {
            inspect(player);
            return true;
        }
        return false;
    }

    private void openGuide(Player player) {
        UUID world = player.getWorld().getUID();
        GalMenu menu = new GalMenu("探险手册", "当前世界：" + player.getWorld().getName()
                + (checkedIn(player) ? "\n你已签到。" : "\n在当前世界签到。"),
                Arrays.asList(
                        new GalMenu.Button("签到", "textures/ui/gal_expedition/check_in.png"),
                        new GalMenu.Button("查看通信能力", "textures/ui/gal_expedition/connection.png")));
        master.showMenu(player, menu, index -> handleChoice(player, world, index),
                () -> ExpeditionInventory.open(this, player, index -> handleChoice(player, world, index)));
    }

    private void handleChoice(Player player, UUID world, int index) {
        // Both the GAL callback and the inventory are only expressions of intent.
        if (!canUse(player) || !world.equals(player.getWorld().getUID())) {
            return;
        }
        if (index == 0) {
            checkIn(player);
        } else if (index == 1) {
            inspect(player);
        } else if (index == GalMenu.UNAVAILABLE) {
            player.sendMessage("手册已超时，请重新打开。");
        }
    }

    private void checkIn(Player player) {
        UUID world = player.getWorld().getUID();
        if (!visits.computeIfAbsent(player.getUniqueId(), id -> new HashSet<>()).add(world)) {
            player.sendMessage("你在此世界已经签到。");
            return;
        }

        player.sendMessage("已在 " + player.getWorld().getName() + " 签到。");
        sendStatus(player);
        Map<String, Object> announcement = new HashMap<>();
        announcement.put("version", 1);
        announcement.put("worldId", world.toString());
        announcement.put("player", player.getName());
        master.notifyToClientsNearby(player, player.getLocation(), 24, NAMESPACE, SERVER,
                "NearbyCheckIn", announcement);
    }

    private void inspect(Player player) {
        player.sendMessage("GAL 会话：" + (master.isClientReady(player) ? "就绪" : "未协商"));
        player.sendMessage("基岩表单：" + (master.supportsBedrockForms(player) ? "可用" : "未识别"));
        if (!gal.canRequest(player, CLIENT_INFO)) {
            player.sendMessage("此客户端未公布版本查询能力。");
            return;
        }
        gal.request(player, CLIENT_INFO, EMPTY).whenComplete((bytes, failure) -> {
            if (!canUse(player)) {
                return;
            }
            if (failure != null || bytes.length == 0 || bytes.length > 64) {
                player.sendMessage("客户端版本查询未完成。");
                return;
            }
            String version = new String(bytes, StandardCharsets.UTF_8);
            if (version.matches("[A-Za-z0-9._-]{1,64}")) {
                player.sendMessage("客户端报告的游戏版本：" + version);
            } else {
                player.sendMessage("客户端返回的版本格式无效。");
            }
        });
    }

    private void sendStatus(Player player) {
        Map<String, Object> status = new HashMap<>();
        status.put("version", 1);
        status.put("worldId", player.getWorld().getUID().toString());
        status.put("worldName", player.getWorld().getName());
        status.put("checkedIn", checkedIn(player));
        master.notifyToClient(player, NAMESPACE, SERVER, "Status", status);
    }

    private boolean checkedIn(Player player) {
        return visits.getOrDefault(player.getUniqueId(), Collections.emptySet()).contains(player.getWorld().getUID());
    }

    private static boolean validVersion(Map<String, Object> data) {
        return Integer.valueOf(1).equals(data.get("version"));
    }

    private static boolean canUse(Player player) {
        return player.isOnline() && Bukkit.getPlayer(player.getUniqueId()) == player && player.hasPermission(ACCESS);
    }
}
