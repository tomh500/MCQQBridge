package top.luotiany1.dimensions;

import java.util.Map;
import top.luotiany1.mcqq.crossplay.GalProgram;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import top.luotiany1.mcqq.crossplay.SpigotMasterGAL;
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
    private final SpigotMasterGAL master;
    private final LunarMaterials materials;
    private final NamespacedKey reserve;

    LunarLifeSupport(DimensionPlugin plugin, SpigotMasterGAL master, LunarMaterials materials) {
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
        if (player.isDead() || (player.getGameMode() != GameMode.SURVIVAL
                && player.getGameMode() != GameMode.ADVENTURE)) return false;
        var pos = player.getLocation();
        boolean pad = Math.abs(pos.getBlockX()) <= 4 && Math.abs(pos.getBlockZ()) <= 4
                && pos.getY() >= LunarGenerator.SURFACE + 1 && pos.getY() < LunarGenerator.SURFACE + 5;
        int previous = remaining(player);
        int refill = !pad && previous <= 1 ? useTank(player) : 0;
        int seconds = next(previous, pad, refill);
        if (previous != seconds) player.getPersistentDataContainer().set(reserve, PersistentDataType.INTEGER, seconds);
        master.programs().update(player, TELEMETRY, seconds);
        boolean hud = master.sdk().content().row(player, ROW, 10,
                (seconds * 20 + CAPACITY - 1) / CAPACITY, 0, SPRITES);
        if ((!hud && previous == CAPACITY && !pad) || (!hud && seconds % 30 == 0 && !pad)
                || seconds == 15 || seconds == 5 || refill > 0) report(player);
        if (previous > 0 && seconds == 0) player.sendMessage("氧气耗尽，正在尝试紧急返航。");
        return seconds == 0 && (previous > 0 || player.getTicksLived() % 200 < 20);
    }

    private int useTank(Player player) {
        if (materials.find(player, Part.MASK) < 0 || materials.find(player, Part.GEAR) < 0) return 0;
        for (var tank : new Part[]{Part.LIGHT_TANK, Part.MEDIUM_TANK, Part.HEAVY_TANK}) {
            int slot = materials.find(player, tank);
            if (slot < 0) continue;
            var stack = player.getInventory().getItem(slot);
            stack.setAmount(stack.getAmount() - 1);
            player.getInventory().setItem(slot, stack.getAmount() == 0 ? null : stack);
            player.sendMessage("已使用" + tank.name + "。");
            return tank == Part.LIGHT_TANK ? 60 : tank == Part.MEDIUM_TANK ? 120 : 180;
        }
        return 0;
    }
}
