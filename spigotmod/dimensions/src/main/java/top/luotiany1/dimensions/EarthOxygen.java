package top.luotiany1.dimensions;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

final class EarthOxygen implements Listener {
    static final String COMPRESSOR = "oxygen_compressor";
    private static final String COLLECTOR = "air_harvester";
    private static final BlockFace[] SIDES = {BlockFace.UP, BlockFace.DOWN, BlockFace.EAST,
            BlockFace.WEST, BlockFace.NORTH, BlockFace.SOUTH};
    static final int BREATH_TICKS = 9;
    private static final int PERIOD = 10;
    private final DimensionPlugin plugin;
    private final Map<Block, UUID> filling = new HashMap<>();

    enum Tank {
        LIGHT("light", 900), MEDIUM("medium", 1800), HEAVY("heavy", 2700);
        final String empty, full;
        final int capacity;

        Tank(String size, int units) {
            String base = "legacy_oxygen_tank_" + size;
            empty = base + "_empty";
            full = base + "_full";
            capacity = units * BREATH_TICKS;
        }

        static Tank find(String id) {
            for (var tank : values()) if (tank.empty.equals(id) || tank.full.equals(id)) return tank;
            return null;
        }

        int ticks(DimensionPlugin plugin, ItemStack stack) {
            if (!full.equals(plugin.earthId(stack))) return 0;
            var data = stack.getItemMeta().getPersistentDataContainer();
            return Math.clamp(data.getOrDefault(new NamespacedKey(plugin, "oxygen_ticks"),
                    PersistentDataType.INTEGER, capacity), 0, capacity);
        }

        ItemStack item(DimensionPlugin plugin, int ticks) {
            if (ticks <= 0) return plugin.earthItem(empty, 1);
            var result = plugin.earthItem(full, 1);
            if (ticks >= capacity) return result;
            var meta = result.getItemMeta();
            meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "oxygen_ticks"),
                    PersistentDataType.INTEGER, ticks);
            meta.setLore(java.util.List.of("氧气余量 " + ((ticks + 19) / 20) + " 秒"));
            result.setItemMeta(meta);
            return result;
        }
    }

    EarthOxygen(DimensionPlugin plugin) { this.plugin = plugin; }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> filling.entrySet().removeIf(entry ->
                !pump(entry.getKey(), Bukkit.getPlayer(entry.getValue()))), PERIOD, PERIOD);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void use(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        Block block = event.getClickedBlock();
        String id = plugin.earthBlocks().idAt(block);
        if (!COLLECTOR.equals(id) && !COMPRESSOR.equals(id)) return;
        Player player = event.getPlayer();
        if (player.isSneaking() && event.hasItem() && event.getItem().getType().isBlock()) return;
        event.setCancelled(true);
        if (!DimensionPlugin.canPlay(player) || player.getGameMode() == GameMode.SPECTATOR) return;
        if (COLLECTOR.equals(id)) {
            player.sendMessage("空气收集机 · " + stored(block) + " / 6000。主世界供电后按需采集，可直连压缩机或使用输气管。");
            return;
        }
        if (Tank.find(plugin.earthId(event.getItem())) == null) {
            player.sendMessage("手持氧气罐右击充氧。收集机和压缩机都需紧邻发电机。");
            return;
        }
        if (filling.containsValue(player.getUniqueId()) || filling.putIfAbsent(block, player.getUniqueId()) != null) {
            player.sendMessage("正在充氧。");
        }
        else player.sendMessage("开始充氧，保持手持氧气罐。切换物品可暂停。");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void broken(BlockBreakEvent event) {
        Block block = event.getBlock();
        filling.remove(block);
        if (COLLECTOR.equals(plugin.earthBlocks().idAt(block))) {
            block.getChunk().getPersistentDataContainer().remove(key(block));
        }
    }

    private NamespacedKey key(Block block) {
        return new NamespacedKey(plugin, "oxygen_buffer/" + (block.getX() & 15) + "/"
                + block.getY() + "/" + (block.getZ() & 15));
    }

    private int stored(Block block) {
        return Math.clamp(block.getChunk().getPersistentDataContainer().getOrDefault(key(block),
                PersistentDataType.INTEGER, 0), 0, 6000);
    }

    private Block collector(Block start) {
        var seen = new HashSet<Block>();
        var queue = new ArrayDeque<Block>();
        seen.add(start);
        queue.add(start);
        var world = start.getWorld();
        while (!queue.isEmpty()) {
            Block block = queue.remove();
            for (var side : SIDES) {
                int y = block.getY() + side.getModY();
                if (y < world.getMinHeight() || y >= world.getMaxHeight()
                        || !world.isChunkLoaded((block.getX() + side.getModX()) >> 4,
                        (block.getZ() + side.getModZ()) >> 4)) continue;
                Block next = block.getRelative(side);
                if (!seen.add(next)) continue;
                String id = plugin.earthBlocks().idAt(next);
                if (COLLECTOR.equals(id)) return next;
                if ("air_duct".equals(id) && seen.size() <= 256) queue.add(next);
            }
        }
        return null;
    }

    static int intake(int remaining, int capacity) {
        return Math.clamp(Math.ceilDiv(capacity - remaining, BREATH_TICKS), 0, PERIOD * 2);
    }

    private boolean pump(Block block, Player player) {
        if (player == null || player.isDead() || player.getGameMode() == GameMode.SPECTATOR
                || !DimensionPlugin.canPlay(player) || player.getWorld() != block.getWorld()
                || player.getLocation().distanceSquared(block.getLocation()) > 64
                || !block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                || !COMPRESSOR.equals(plugin.earthBlocks().idAt(block))) return false;
        var inventory = player.getInventory();
        var held = inventory.getItemInMainHand();
        var tank = Tank.find(plugin.earthId(held));
        if (tank == null) return false;
        int ticks = tank.ticks(plugin, held);
        int amount = intake(ticks, tank.capacity);
        if (amount == 0) {
            player.sendMessage("氧气罐已满。");
            return false;
        }
        Block source = collector(block);
        if (source == null || !plugin.earthWorld(source.getWorld())) {
            player.sendMessage("请在主世界连接空气收集机。");
            return false;
        }
        int oxygen = stored(source);
        var data = source.getChunk().getPersistentDataContainer();
        if (oxygen < amount) {
            if (!EarthFluids.takeEnergy(plugin, source, 10 * PERIOD)) {
                player.sendMessage("空气收集机供电不足。");
                return false;
            }
            oxygen += 93;
            data.set(key(source), PersistentDataType.INTEGER, oxygen);
        }
        if (!EarthFluids.takeEnergy(plugin, block, 15 * ((amount + 1) / 2))) {
            player.sendMessage("氧气压缩机供电不足。");
            return false;
        }
        data.set(key(source), PersistentDataType.INTEGER, oxygen - amount);
        ticks = Math.min(tank.capacity, ticks + amount * BREATH_TICKS);
        var remainder = held.clone();
        inventory.setItemInMainHand(tank.item(plugin, ticks));
        if (remainder.getAmount() > 1) {
            remainder.setAmount(remainder.getAmount() - 1);
            plugin.giveItem(player, remainder);
        }
        if (ticks == tank.capacity) player.sendMessage("充氧完成，可供氧 " + ticks / 20 + " 秒。");
        return ticks < tank.capacity;
    }
}
