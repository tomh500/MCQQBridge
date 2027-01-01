package top.luotiany1.dimensions;

import java.util.Map;
import top.luotiany1.mcqq.crossplay.GalProgram;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import top.luotiany1.mcqq.crossplay.SpigotMaster;
import static top.luotiany1.dimensions.LunarMaterials.Part;

/** Personal reserve survives reconnects. The landing platform always supplies air. */
final class LunarLifeSupport {
    static final GalProgram TELEMETRY = new GalProgram("shenggaladimensions:telemetry",
            "MAX 180\nLE 0 FF4141 氧气耗尽 紧急返航\nLE 15 FF8152 氧气告急 立即返回\n"
            + "LE 60 FFD966 氧气偏低\nLE 180 65DFEA 随身氧气");
    private static final int CAPACITY = 180;
    private static final String ROW = "shenggaladimensions:oxygen";
    private static final Map<String,String> SPRITES = Map.of(
            "full", "shenggaladimensions:oxygen/full", "half", "shenggaladimensions:oxygen/half",
            "empty", "shenggaladimensions:oxygen/empty");
    private final SpigotMaster master;
    private final DimensionPlugin plugin;
    private final LunarMaterials materials;
    private final NamespacedKey reserve;

    LunarLifeSupport(DimensionPlugin plugin, SpigotMaster master, LunarMaterials materials) {
        this.plugin = plugin;
        this.master = master;
        this.materials = materials;
        reserve = new NamespacedKey(plugin, "oxygen_seconds");
    }

    private int remaining(Player player) {
        return Math.clamp(player.getPersistentDataContainer()
                .getOrDefault(reserve, PersistentDataType.INTEGER, CAPACITY), 0, CAPACITY);
    }

    void report(Player player) {
        player.sendMessage("随身氧气 " + remaining(player) + " / " + CAPACITY + " 秒。回着陆平台或使用氧气装备补充。");
        var stack = player.getInventory().getItemInOffHand();
        var tank = EarthOxygen.Tank.find(plugin.earthId(stack));
        if (tank != null) player.sendMessage("副手氧气罐剩余 " + Math.ceilDiv(tank.ticks(plugin, stack), 20) + " 秒。");
    }

    void leave(Player player) {
        player.getPersistentDataContainer().remove(reserve);
        master.sdk().content().hide(player, ROW);
        master.programs().update(player, TELEMETRY, -1);
    }

    static int next(int seconds, boolean pad, int refill) {
        return pad ? CAPACITY : Math.clamp(seconds - 1 + refill, 0, CAPACITY);
    }

    boolean tick(Player player) {
        if (!DimensionPlugin.canPlay(player) || player.isDead() || (player.getGameMode() != GameMode.SURVIVAL
                && player.getGameMode() != GameMode.ADVENTURE)) return false;
        var pos = player.getLocation();
        boolean pad = Math.abs(pos.getBlockX()) <= 4 && Math.abs(pos.getBlockZ()) <= 4
                && pos.getY() >= LunarGenerator.SURFACE + 1 && pos.getY() < LunarGenerator.SURFACE + 5;
        pad |= EarthOxygen.breathable(player);
        int previous = remaining(player);
        int refill = pad ? 0 : useTank(player, previous);
        int seconds = next(previous, pad, refill);
        if (previous != seconds) player.getPersistentDataContainer().set(reserve, PersistentDataType.INTEGER, seconds);
        master.programs().update(player, TELEMETRY, seconds);
        boolean hud = master.sdk().content().row(player, ROW, 10,
                (seconds * 20 + CAPACITY - 1) / CAPACITY, 0, SPRITES);
        if (refill != 1 && ((!hud && !pad && (previous == CAPACITY || seconds % 30 == 0))
                || seconds == 15 || seconds == 5 || refill > 1)) report(player);
        if (previous > 0 && seconds == 0) player.sendMessage("氧气耗尽，正在尝试紧急返航。");
        return seconds == 0 && (previous > 0 || player.getTicksLived() % 200 < 20);
    }

    private int useTank(Player player, int previous) {
        var inventory = player.getInventory();
        if (materials.partOf(inventory.getHelmet()) != Part.MASK
                || materials.partOf(inventory.getChestplate()) != Part.GEAR) return 0;
        var stack = inventory.getItemInOffHand();
        var cylinder = EarthOxygen.Tank.find(plugin.earthId(stack));
        if (cylinder != null) {
            int ticks = cylinder.ticks(plugin, stack);
            if (ticks == 0) return 0;
            int left = Math.max(0, ticks - 20);
            var remainder = stack.clone();
            inventory.setItemInOffHand(cylinder.item(plugin, left));
            if (remainder.getAmount() > 1) {
                remainder.setAmount(remainder.getAmount() - 1);
                plugin.giveItem(player, remainder);
            }
            if (left == 0) player.sendMessage("氧气罐已空，切换为随身储备。");
            return 1;
        }
        if (previous > 1) return 0;
        Part tank = materials.partOf(stack);
        int refill = tank == Part.LIGHT_TANK ? 60 : tank == Part.MEDIUM_TANK ? 120 : tank == Part.HEAVY_TANK ? 180 : 0;
        if (refill == 0) return 0;
        var empty = switch (tank) {
            case LIGHT_TANK -> EarthOxygen.Tank.LIGHT;
            case MEDIUM_TANK -> EarthOxygen.Tank.MEDIUM;
            case HEAVY_TANK -> EarthOxygen.Tank.HEAVY;
            default -> throw new IllegalStateException("Not an oxygen tank");
        };
        if (stack.getAmount() == 1) inventory.setItemInOffHand(empty.item(plugin, 0));
        else {
            stack.setAmount(stack.getAmount() - 1);
            inventory.setItemInOffHand(stack);
            plugin.giveItem(player, empty.item(plugin, 0));
        }
        player.sendMessage("已使用" + tank.name + "。");
        return refill;
    }
}
