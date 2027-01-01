package top.luotiany1.dimensions;

import java.util.LinkedHashMap;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Lightable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

final class EarthLighting implements Listener {
    static final String SENSOR = "air_sensor", GLOW = "oxygen_independent_torch",
            WARM = "pressure_torch_warm", COLD = "pressure_torch_cold";
    static final Set<Material> ALTERNATES = Set.of(Material.REDSTONE_BLOCK, Material.WALL_TORCH,
            Material.SOUL_WALL_TORCH, Material.REDSTONE_TORCH, Material.REDSTONE_WALL_TORCH);
    private final DimensionPlugin plugin;
    private final LinkedHashMap<Block, Long> pending = new LinkedHashMap<>();
    private final String namespace;
    private long tick;

    EarthLighting(DimensionPlugin plugin) {
        this.plugin = plugin;
        namespace = new org.bukkit.NamespacedKey(plugin, "lighting").getNamespace();
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (var world : Bukkit.getWorlds()) for (var chunk : world.getLoadedChunks()) restore(chunk);
        Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1, 1);
    }

    static boolean pressure(String id) {
        return WARM.equals(id) || COLD.equals(id);
    }

    static boolean normal(Material type) {
        return type == Material.TORCH || type == Material.WALL_TORCH;
    }

    static Material dropped(Material block) {
        return switch (block) {
            case WALL_TORCH -> Material.TORCH;
            case SOUL_WALL_TORCH -> Material.SOUL_TORCH;
            case REDSTONE_WALL_TORCH -> Material.REDSTONE_TORCH;
            default -> block;
        };
    }

    static boolean matches(String id, Material type) {
        if (SENSOR.equals(id)) return type == Material.SMOOTH_STONE || type == Material.REDSTONE_BLOCK;
        // Old saves used a solid carrier. Keep it intact until the player re-places it.
        if (GLOW.equals(id)) return type == Material.SMOOTH_STONE || dropped(type) == Material.SOUL_TORCH;
        return pressure(id) && (type == Material.SMOOTH_STONE || normal(type)
                || COLD.equals(id) && dropped(type) == Material.REDSTONE_TORCH);
    }

    @EventHandler
    public void load(ChunkLoadEvent event) {
        restore(event.getChunk());
    }

    private void restore(Chunk chunk) {
        var data = chunk.getPersistentDataContainer();
        if (data.isEmpty()) return;
        for (var key : data.getKeys()) {
            if (!namespace.equals(key.getNamespace()) || !key.getKey().startsWith(CatalogBlocks.MARKER_PREFIX)
                    || !data.has(key, PersistentDataType.STRING)) continue;
            String id = data.get(key, PersistentDataType.STRING);
            if (!pressure(id) && !SENSOR.equals(id)) continue;
            int pos;
            try {
                pos = Integer.parseInt(key.getKey().substring(CatalogBlocks.MARKER_PREFIX.length()));
            } catch (NumberFormatException ignored) {
                continue;
            }
            int y = pos >> 8;
            if (y < chunk.getWorld().getMinHeight() || y >= chunk.getWorld().getMaxHeight()) continue;
            schedule(chunk.getBlock(pos & 15, y, (pos >> 4) & 15));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (!event.canBuild()) return;
        var block = event.getBlockPlaced();
        if (normal(block.getType()) || SENSOR.equals(plugin.earthId(event.getItemInHand()))) schedule(block);
    }

    private void schedule(Block block) {
        pending.putFirst(block, tick);
    }

    private void step() {
        tick++;
        for (int i = 0; i < 32 && !pending.isEmpty() && pending.firstEntry().getValue() <= tick; i++) {
            Block block = pending.pollFirstEntry().getKey();
            var world = block.getWorld();
            if (!world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) continue;
            String id = plugin.earthBlocks().idAt(block);
            boolean sensor = SENSOR.equals(id);
            if (!sensor && (!pressure(id) || block.getType() == Material.SMOOTH_STONE)) continue;
            boolean moon = plugin.isLunar(world);
            boolean air = !moon || oxygen(block, sensor);
            if (sensor) {
                Material next = air ? Material.REDSTONE_BLOCK : Material.SMOOTH_STONE;
                if (block.getType() != next) plugin.earthBlocks().setLighting(block, id, id, next.createBlockData());
            } else {
                updateTorch(block, id, air);
            }
            if (moon) pending.put(block, tick + 50);
        }
    }

    private static boolean oxygen(Block block, boolean sensor) {
        var center = block.getLocation().add(.5, .5, .5);
        if (EarthOxygen.breathable(center)) return true;
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
            if (!sample(sensor, dx, dy, dz)) continue;
            if (!block.getWorld().isChunkLoaded((block.getX() + dx) >> 4, (block.getZ() + dz) >> 4)) continue;
            if (EarthOxygen.breathable(center.clone().add(dx, dy, dz))) return true;
        }
        return false;
    }

    static boolean sample(boolean sensor, int dx, int dy, int dz) {
        int distance = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
        return sensor ? distance > 0 : distance == 1;
    }

    private void updateTorch(Block block, String id, boolean air) {
        String next = air ? WARM : COLD;
        var old = block.getBlockData();
        if (id.equals(next) && normal(block.getType()) == air
                && !(old instanceof Lightable light && light.isLit())) return;
        Material type = old instanceof Directional
                ? (air ? Material.WALL_TORCH : Material.REDSTONE_WALL_TORCH)
                : (air ? Material.TORCH : Material.REDSTONE_TORCH);
        var data = type.createBlockData();
        if (old instanceof Directional source && data instanceof Directional dest) dest.setFacing(source.getFacing());
        if (data instanceof Lightable light) light.setLit(false);
        plugin.earthBlocks().setLighting(block, id, next, data);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void keepCold(BlockRedstoneEvent event) {
        Block block = event.getBlock();
        if (event.getNewCurrent() > 0 && dropped(block.getType()) == Material.REDSTONE_TORCH
                && COLD.equals(plugin.earthBlocks().idAt(block))) event.setNewCurrent(0);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void inspect(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.hasItem()
                || event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
                || !DimensionPlugin.canPlay(event.getPlayer())) return;
        var block = event.getClickedBlock();
        if (SENSOR.equals(plugin.earthBlocks().idAt(block))) {
            event.getPlayer().sendMessage(block.getType() == Material.REDSTONE_BLOCK
                    ? "气压传感器：有氧，红石输出 15。" : "气压传感器：无氧，红石输出 0。");
        }
    }
}
