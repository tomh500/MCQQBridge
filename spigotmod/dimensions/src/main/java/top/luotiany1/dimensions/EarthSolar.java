package top.luotiany1.dimensions;

import java.util.LinkedHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.persistence.PersistentDataType;

final class EarthSolar implements Listener {
    private final DimensionPlugin plugin;
    private final String namespace;
    private final LinkedHashMap<Block, Long> panels = new LinkedHashMap<>();
    private long tick;

    EarthSolar(DimensionPlugin plugin) {
        this.plugin = plugin;
        namespace = new NamespacedKey(plugin, "solar").getNamespace();
    }

    static boolean advanced(String id) { return "advanced_solar_panel".equals(id); }
    static boolean panel(String id) {
        return advanced(id) || "basic_solar_panel".equals(id) || "photovoltaic_array".equals(id);
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (var world : Bukkit.getWorlds()) {
            if (plugin.earthWorld(world)) for (var chunk : world.getLoadedChunks()) restore(chunk);
        }
        Bukkit.getScheduler().runTaskTimer(plugin, this::generate, 1, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (event.canBuild() && plugin.earthWorld(event.getBlock().getWorld())
                && panel(plugin.earthId(event.getItemInHand()))) panels.put(event.getBlock(), tick);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void remove(BlockBreakEvent event) { panels.remove(event.getBlock()); }

    @EventHandler
    public void load(ChunkLoadEvent event) {
        if (!event.isNewChunk() && plugin.earthWorld(event.getWorld())) restore(event.getChunk());
    }

    @EventHandler
    public void unload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        panels.keySet().removeIf(block -> block.getWorld().equals(chunk.getWorld())
                && block.getX() >> 4 == chunk.getX() && block.getZ() >> 4 == chunk.getZ());
    }

    private void restore(Chunk chunk) {
        var data = chunk.getPersistentDataContainer();
        for (var key : data.getKeys()) {
            if (!namespace.equals(key.getNamespace()) || !key.getKey().startsWith(CatalogBlocks.MARKER_PREFIX)
                    || !data.has(key, PersistentDataType.STRING) || !panel(data.get(key, PersistentDataType.STRING))) continue;
            try {
                int pos = Integer.parseInt(key.getKey().substring(CatalogBlocks.MARKER_PREFIX.length()));
                int y = pos >> 8;
                if (y >= chunk.getWorld().getMinHeight() && y < chunk.getWorld().getMaxHeight()) {
                    panels.put(chunk.getBlock(pos & 15, y, (pos >> 4) & 15), tick);
                }
            } catch (NumberFormatException ignored) { }
        }
    }

    // Evaluate loaded panels in rotation, once per second. No generation credit while unloaded.
    private void generate() {
        tick++;
        for (int i = 0; i < 8 && !panels.isEmpty(); i++) {
            long elapsed = tick - panels.firstEntry().getValue();
            if (elapsed < 20) break;
            Block block = panels.pollFirstEntry().getKey();
            var world = block.getWorld();
            if (!world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) continue;
            String id = plugin.earthBlocks().idAt(block);
            if (!panel(id)) continue;
            panels.put(block, tick);
            int max = EarthPower.capacity(id);
            int current = EarthPower.stored(plugin, block, max);
            if (current == max) continue;
            int output = output(block, id);
            if (output > 0) EarthPower.store(plugin, block, Math.min(max, current + output * (int) Math.min(100, elapsed)));
        }
    }

    static int output(Block block, String id) {
        var world = block.getWorld();
        if (world.hasStorm() || world.isThundering() || world.getTime() >= 12000) return 0;
        double sun = angle(world.getTime());
        double tilt = advanced(id) ? Math.clamp(sun, 50, 150) : 77.5;
        return generation(sun, tilt, exposure(block, tilt));
    }

    static double angle(long time) {
        double day = time / 24000.0 - 0.25;
        day -= Math.floor(day);
        double smooth = (2 * day + 0.5 - 0.5 * Math.cos(day * Math.PI)) / 3;
        return ((smooth + 0.21530944) * 360) % 360;
    }

    static int generation(double sun, double tilt, int cells) {
        double alignment = Math.max(0, 1 - Math.abs(tilt - sun) / 180);
        return (int) Math.clamp(5 * cells * alignment * alignment * alignment, 0, 200);
    }

    private static int exposure(Block block, double tilt) {
        var world = block.getWorld();
        double slope = Math.toRadians(tilt - 77.5);
        int cells = 0;
        for (int dx = -1; dx <= 1; dx++) {
            column: for (int dz = -1; dz <= 1; dz++) {
                int z = block.getZ() + dz;
                for (int d = 0; d < 100; d++) {
                    int x = block.getX() + dx - (int) (d * Math.sin(slope));
                    int y = block.getY() + 3 + (int) (d * Math.cos(slope));
                    if (y >= world.getMaxHeight()) break;
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) continue column;
                    var cell = world.getBlockAt(x, y, z);
                    if (cell.getType().isOccluding()) continue column;
                    if (slope == 0) {
                        if (cell.getLightFromSky() < 15) continue column;
                        break;
                    }
                }
                cells++;
            }
        }
        return cells;
    }
}
