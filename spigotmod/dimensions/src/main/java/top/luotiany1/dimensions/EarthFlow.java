package top.luotiany1.dimensions;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.joml.Matrix4f;

/** Only source blocks are persisted. A stream is a temporary visual layer over empty space. */
final class EarthFlow implements Listener {
    private static final BlockFace[] FACES = {BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH,
            BlockFace.EAST, BlockFace.WEST, BlockFace.UP};
    private static final int LIMIT = 2048, BUDGET = 32;
    private record Stream(Block parent, String id, int level, BlockDisplay display) {}
    private final Map<Block, Stream> streams = new HashMap<>();
    private final LinkedHashMap<Block, Long> pending = new LinkedHashMap<>();
    private final DimensionPlugin plugin;
    private final String namespace;
    private long tick;
    private boolean ignited;

    long currentTick() { return tick; }

    EarthFlow(DimensionPlugin plugin) {
        this.plugin = plugin;
        namespace = new org.bukkit.NamespacedKey(plugin, "oil").getNamespace();
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1, 1);
        for (var world : Bukkit.getWorlds()) for (var chunk : world.getLoadedChunks()) restore(chunk);
    }

    private static Block neighbour(Block block, BlockFace face) {
        var world = block.getWorld();
        int x = block.getX() + face.getModX(), z = block.getZ() + face.getModZ(), y = block.getY() + face.getModY();
        if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) return null;
        var target = block.getRelative(face);
        return world.getWorldBorder().isInside(target.getLocation()) ? target : null;
    }

    private void queue(Block block, int delay) {
        if (block != null && (pending.size() < LIMIT * 4 || streams.containsKey(block))) {
            pending.putIfAbsent(block, tick + delay);
        }
    }

    void changed(Block block) {
        if (streams.containsKey(block) || CatalogBlocks.isFluid(plugin.earthBlocks().idAt(block))) queue(block, 1);
        for (var face : FACES) {
            var next = neighbour(block, face);
            if (next != null && (streams.containsKey(next) || CatalogBlocks.isFluid(plugin.earthBlocks().idAt(next)))) {
                queue(next, 1);
            }
        }
    }

    static int nextLevel(int current, boolean down, boolean canFall) {
        if (down) return 1;
        return canFall || current >= 2 ? -1 : current + 1;
    }

    private void step() {
        tick++;
        ignited = false;
        for (int count = Math.min(pending.size(), BUDGET); count > 0; count--) {
            var task = pending.pollFirstEntry();
            var block = task.getKey();
            if (task.getValue() > tick) pending.put(block, task.getValue());
            else if (block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) update(block);
        }
    }

    private boolean supported(Block block, Stream stream) {
        Block parent = stream.parent;
        if (!parent.getWorld().isChunkLoaded(parent.getX() >> 4, parent.getZ() >> 4)) return false;
        Stream upstream = streams.get(parent);
        if (upstream == null && !stream.id.equals(plugin.earthBlocks().idAt(parent))) return false;
        if (upstream != null && !stream.id.equals(upstream.id)) return false;
        var below = neighbour(parent, BlockFace.DOWN);
        return nextLevel(upstream == null ? 0 : upstream.level, parent.getY() > block.getY(),
                below != null && below.isEmpty()) == stream.level;
    }

    private void update(Block block) {
        Stream stream = streams.get(block);
        if (stream != null && (!block.isEmpty() || !stream.display.isValid() || !supported(block, stream))) {
            streams.remove(block);
            stream.display.remove();
            changed(block);
            return;
        }
        String id = stream == null ? plugin.earthBlocks().idAt(block) : stream.id;
        if (!CatalogBlocks.isFluid(id) || !block.getWorld().getWorldBorder().isInside(block.getLocation())) return;
        int delay = EarthFluids.OIL.equals(id) ? 7 : 4;
        for (var face : FACES) {
            var next = neighbour(block, face);
            if (next == null) continue;
            var type = next.getType();
            if ((type == Material.FIRE || type == Material.SOUL_FIRE || type == Material.LAVA)
                    && plugin.earthWorld(block.getWorld())) {
                if (ignited) queue(block, delay);
                else ignite(block, stream, id);
                return;
            }
        }
        var below = neighbour(block, BlockFace.DOWN);
        boolean falling = below != null && below.isEmpty();
        for (var face : FACES) {
            if (face == BlockFace.UP) continue;
            int level = nextLevel(stream == null ? 0 : stream.level, face == BlockFace.DOWN, falling);
            if (level < 0 || streams.size() >= LIMIT) continue;
            var next = neighbour(block, face);
            if (next == null || !next.isEmpty() || streams.containsKey(next)) continue;
            var event = new BlockFromToEvent(block, face);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled() || !next.isEmpty()) continue;
            var display = next.getWorld().spawn(next.getLocation(), BlockDisplay.class, entity -> {
                entity.setPersistent(false);
                entity.setInvulnerable(true);
                entity.setBlock((EarthFluids.OIL.equals(id) ? Material.BLACK_STAINED_GLASS
                        : Material.YELLOW_STAINED_GLASS).createBlockData());
                float height = face == BlockFace.DOWN ? 1F : (3 - level) / 3F;
                entity.setTransformationMatrix(new Matrix4f().scaling(1F, height, 1F));
            });
            streams.put(next, new Stream(block, id, level, display));
            queue(next, delay);
        }
    }

    private void ignite(Block block, Stream stream, String id) {
        var world = block.getWorld();
        var center = block.getLocation().add(0.5, 0.5, 0.5);
        // Follow a stream to its source. Consuming just a display would reignite it forever.
        for (int i = 0; stream != null; i++) {
            if (i >= LIMIT) return;
            block = stream.parent;
            if (!world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) return;
            stream = streams.get(block);
        }
        if (!id.equals(plugin.earthBlocks().idAt(block)) || !world.getWorldBorder().isInside(block.getLocation())) return;
        ignited = true;
        plugin.earthBlocks().setFluid(block, null);
        changed(block);
        if (EarthFluids.OIL.equals(id)) {
            world.spawnParticle(Particle.FLAME, center, 24, .3, .3, .3, .02);
            world.playSound(center, Sound.BLOCK_FIRE_AMBIENT, 1, 1);
        } else {
            int x = center.getBlockX(), z = center.getBlockZ();
            for (int cx = (x - 14) >> 4; cx <= (x + 14) >> 4; cx++) {
                for (int cz = (z - 14) >> 4; cz <= (z + 14) >> 4; cz++) {
                    if (!world.isChunkLoaded(cx, cz)) {
                        world.spawnParticle(Particle.EXPLOSION_EMITTER, center, 1);
                        return;
                    }
                }
            }
            world.createExplosion(center, 6F, false, false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) { changed(event.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) { if (event.canBuild()) changed(event.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFire(BlockIgniteEvent event) { changed(event.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLava(BlockFromToEvent event) {
        if (event.getBlock().getType() == Material.LAVA) {
            var next = neighbour(event.getBlock(), event.getFace());
            if (next != null) changed(next);
        }
    }

    @EventHandler
    public void load(ChunkLoadEvent event) { if (!event.isNewChunk()) restore(event.getChunk()); }

    private void restore(Chunk chunk) {
        var data = chunk.getPersistentDataContainer();
        for (var key : data.getKeys()) {
            if (!key.getNamespace().equals(namespace)
                    || !key.getKey().startsWith(CatalogBlocks.MARKER_PREFIX)
                    || !data.has(key, PersistentDataType.STRING)
                    || !CatalogBlocks.isFluid(data.get(key, PersistentDataType.STRING))) continue;
            try {
                int pos = Integer.parseInt(key.getKey().substring(CatalogBlocks.MARKER_PREFIX.length()));
                int y = pos >> 8;
                if (y >= chunk.getWorld().getMinHeight() && y < chunk.getWorld().getMaxHeight()) {
                    queue(chunk.getBlock(pos & 15, y, pos >> 4 & 15), 1);
                }
            } catch (NumberFormatException ignored) { }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void unload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        pending.keySet().removeIf(block -> inside(block, chunk));
        streams.entrySet().removeIf(entry -> {
            if (inside(entry.getKey(), chunk)) {
                entry.getValue().display.remove();
                return true;
            }
            if (inside(entry.getValue().parent, chunk)) queue(entry.getKey(), 1);
            return false;
        });
    }

    private static boolean inside(Block block, Chunk chunk) {
        return block.getWorld().equals(chunk.getWorld()) && (block.getX() >> 4) == chunk.getX()
                && (block.getZ() >> 4) == chunk.getZ();
    }

    @EventHandler
    public void disable(PluginDisableEvent event) {
        if (event.getPlugin() != plugin) return;
        streams.values().forEach(stream -> stream.display.remove());
        streams.clear();
        pending.clear();
    }
}
