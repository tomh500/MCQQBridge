package top.luotiany1.dimensions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.joml.Matrix4f;

/** Chunk markers are authoritative. Displays are temporary and never saved to the world. */
final class CatalogDisplays implements Listener {
    private static final BlockFace[] FACES = {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH,
            BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
    // Legacy machines, flat sprites and partial models share the same collision carrier.
    private static final Set<String> CUBE_FAMILIES = Set.of(
            "asteroid_matrix", "extractor_berth", "pressure_hatch_frame", "foundry_stock",
            "lunar_regolith_family", "freight_transfer", "propellant_transfer", "workshop_station",
            "component_station", "power_station", "flight_assembly_bench", "air_harvester",
            "air_pressure_pump", "air_sensor", "air_distributor", "air_regulator", "radio_array",
            "liquid_processor", "sealed_service_port", "orbital_slab_double", "photovoltaic_array",
            "orbital_hub", "telemetry_node", "planetary_control_station", "planetary_process_station",
            "red_planet_matrix", "unrefined_feedstock", "liquid_propellant", "bio_suspension");

    private record ChunkId(UUID world, int x, int z) {
        ChunkId(Chunk chunk) {
            this(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ());
        }
    }

    record Edge(int x, int y, int z, boolean lunar) {
        static boolean atBorder(int x, int z) {
            return (x & 15) == 0 || (x & 15) == 15 || (z & 15) == 0 || (z & 15) == 15;
        }

        boolean touches(int chunkX, int chunkZ) {
            int dx = chunkX - (x >> 4), dz = chunkZ - (z >> 4);
            return dz == 0 && (dx == -1 && (x & 15) == 0 || dx == 1 && (x & 15) == 15)
                    || dx == 0 && (dz == -1 && (z & 15) == 0 || dz == 1 && (z & 15) == 15);
        }
    }

    private final DimensionPlugin plugin;
    private final LunarMaterials materials;
    private final String namespace;
    private final Map<ChunkId, Map<NamespacedKey, ItemDisplay>> active = new HashMap<>();
    // Include hidden markers: their only exposed face may be in a chunk that loads later.
    private final Map<ChunkId, Map<NamespacedKey, Edge>> edges = new HashMap<>();

    CatalogDisplays(DimensionPlugin plugin, String namespace) {
        this.plugin = plugin;
        materials = plugin.lunarMaterials();
        this.namespace = namespace;
    }

    void register() {
        materials.displays(this);
        BuildingShapes.register(plugin, this);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (var world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) restore(chunk);
        }
    }

    void unregister() {
        materials.displays(null);
        HandlerList.unregisterAll(this);
        active.values().forEach(displays -> displays.values().forEach(ItemDisplay::remove));
        active.clear();
        edges.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLoad(ChunkLoadEvent event) {
        var chunk = event.getChunk();
        boolean restoreMarkers = !event.isNewChunk() && !chunk.getPersistentDataContainer().isEmpty();
        refreshAfterChange(chunk, restoreMarkers);
    }

    private void refreshAfterChange(Chunk chunk, boolean restoreMarkers) {
        var changed = new ChunkId(chunk);
        var world = chunk.getWorld();
        var neighbours = new java.util.ArrayList<ChunkId>(4);
        if (!edges.isEmpty()) for (var face : FACES) {
            if (face.getModY() != 0) continue;
            var owner = new ChunkId(changed.world, changed.x + face.getModX(), changed.z + face.getModZ());
            if (edges.containsKey(owner)) neighbours.add(owner);
        }
        if (!restoreMarkers && neighbours.isEmpty()) return;
        // Spawns during ChunkLoadEvent can enter the world before isValid becomes true.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (Bukkit.getWorld(changed.world) != world) return;
            if (restoreMarkers && chunk.isLoaded()) restore(chunk);
            for (var owner : neighbours) {
                var markers = edges.get(owner);
                if (markers == null || !world.isChunkLoaded(owner.x, owner.z)) continue;
                for (var entry : List.copyOf(markers.entrySet())) {
                    Edge edge = entry.getValue();
                    if (!edge.touches(changed.x, changed.z)) continue;
                    var block = world.getBlockAt(edge.x, edge.y, edge.z);
                    var display = active.getOrDefault(owner, Map.of()).get(entry.getKey());
                    if (exposed(block) == (display != null && display.isValid())) continue;
                    if (edge.lunar) updateOre(block, materials.placedOre(block));
                    else {
                        String id = plugin.earthBlocks().idAt(block);
                        update(block, entry.getKey(), id == null ? null : LunarBlockCatalog.find(id).orElse(null));
                    }
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUnload(ChunkUnloadEvent event) {
        var owner = new ChunkId(event.getChunk());
        edges.remove(owner);
        var displays = active.remove(owner);
        if (displays != null) displays.values().forEach(ItemDisplay::remove);
        refreshAfterChange(event.getChunk(), false);
    }

    private void restore(Chunk chunk) {
        var data = chunk.getPersistentDataContainer();
        if (data.isEmpty()) return;
        materials.restoreOres(chunk);
        for (var key : data.getKeys()) {
            if (!key.getNamespace().equals(namespace) || !key.getKey().startsWith(CatalogBlocks.MARKER_PREFIX)
                    || !data.has(key, PersistentDataType.STRING)) continue;
            var entry = LunarBlockCatalog.find(data.get(key, PersistentDataType.STRING)).orElse(null);
            if (!hasDisplay(entry)) continue;
            int position;
            try {
                position = Integer.parseInt(key.getKey().substring(CatalogBlocks.MARKER_PREFIX.length()));
            } catch (NumberFormatException ignored) {
                continue;
            }
            int y = position >> 8;
            if (y < chunk.getWorld().getMinHeight() || y >= chunk.getWorld().getMaxHeight()) continue;
            Block block = chunk.getBlock(position & 15, y, (position >> 4) & 15);
            if (block.getType() == entry.placedCarrier() || EarthLighting.matches(entry.id(), block.getType())) {
                update(block, key, entry);
            }
        }
    }

    static boolean hasDisplay(LunarBlockCatalog.Entry entry) {
        return entry != null && (BuildingShapes.supports(entry.id()) ||
                RocketPlatform.PAD_ID.equals(entry.id()) || "dense_ice".equals(entry.id()) ||
                entry.placedCarrier() == Material.SMOOTH_STONE
                && (entry.source().metadata() >= 0 || CUBE_FAMILIES.contains(entry.id())));
    }

    private static Block neighbour(Block block, BlockFace face) {
        int x = block.getX() + face.getModX(), z = block.getZ() + face.getModZ();
        int y = block.getY() + face.getModY();
        var world = block.getWorld();
        if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) {
            return null;
        }
        return block.getRelative(face);
    }

    private static boolean exposed(Block block) {
        for (var face : FACES) {
            var adjacent = neighbour(block, face);
            if (adjacent != null && !adjacent.getType().isOccluding()) return true;
        }
        return false;
    }

    void afterBreak(Block block) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) refreshNeighbours(block);
        });
    }

    private static boolean needsExposure(String id) {
        return EarthOres.Ore.find(id) != null || CatalogBlocks.isFluid(id);
    }

    void refreshNeighbours(Block block) {
        for (var face : FACES) {
            var adjacent = neighbour(block, face);
            if (adjacent == null) continue;
            if (adjacent.getType() != Material.SMOOTH_STONE) {
                String ore = materials.placedOre(adjacent);
                if (ore != null) updateOre(adjacent, ore);
                continue;
            }
            var data = adjacent.getChunk().getPersistentDataContainer();
            var key = CatalogBlocks.markerKey(plugin, adjacent);
            String id = data.get(key, PersistentDataType.STRING);
            if (needsExposure(id)) update(adjacent, key, LunarBlockCatalog.find(id).orElseThrow());
        }
    }

    void update(Block block, NamespacedKey key, LunarBlockCatalog.Entry entry) {
        render(block, key, hasDisplay(entry) ? entry.id() : null, entry != null && needsExposure(entry.id()), false);
    }

    void updateOre(Block block, String id) {
        var key = new NamespacedKey(plugin, "lunar_display/" + block.getY() + "/" +
                (block.getX() & 15) + "/" + (block.getZ() & 15));
        render(block, key, id, true, true);
    }

    static Matrix4f padTransform(boolean center) {
        // The pack's pad spans y=-0.5..-0.3125 relative to the block centre.
        float scale = (center ? .39f : .2f) / (float) RocketPlatform.PAD_HEIGHT;
        return new Matrix4f().translation(0, (scale - 1) / 2, 0).scale(1.003f, scale, 1.003f);
    }

    private void render(Block block, NamespacedKey key, String id, boolean visibleOnly, boolean lunar) {
        var chunkId = new ChunkId(block.getChunk());
        if (Edge.atBorder(block.getX(), block.getZ())) {
            if (id != null && visibleOnly) {
                edges.computeIfAbsent(chunkId, ignored -> new HashMap<>()).put(key,
                        new Edge(block.getX(), block.getY(), block.getZ(), lunar));
            } else {
                var markers = edges.get(chunkId);
                if (markers != null) {
                    markers.remove(key);
                    if (markers.isEmpty()) edges.remove(chunkId);
                }
            }
        }
        var displays = active.get(chunkId);
        if (displays != null) {
            var previous = displays.remove(key);
            if (previous != null) previous.remove();
            if (displays.isEmpty()) active.remove(chunkId);
        }
        if (id == null || visibleOnly && !exposed(block)) return;
        var model = new ItemStack(Material.SMOOTH_STONE);
        var meta = model.getItemMeta();
        meta.setItemModel(new NamespacedKey(plugin, id));
        if (BuildingShapes.supports(id)) BuildingShapes.configure(meta, block.getBlockData(), id);
        model.setItemMeta(meta);
        var center = block.getLocation().add(0.5, 0.5, 0.5);
        var display = block.getWorld().spawn(center, ItemDisplay.class, entity -> {
            entity.setPersistent(false);
            entity.setInvulnerable(true);
            entity.setItemStack(model);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            // Clear the carrier faces and avoid sampling light from inside opaque stone.
            if (RocketPlatform.PAD_ID.equals(id)) {
                var link = CatalogBlocks.padLinkKey(plugin, block);
                var offset = block.getChunk().getPersistentDataContainer().get(link, PersistentDataType.BYTE);
                entity.setTransformationMatrix(padTransform(offset != null && offset == 4));
            } else if (!BuildingShapes.supports(id)) entity.setTransformationMatrix(new Matrix4f().scaling(1.003f));
            entity.setBrightness(new Display.Brightness("survey_lamp".equals(id) ? 15 : 8, 15));
            entity.setDisplayWidth(1.1f);
            entity.setDisplayHeight(1.1f);
        });
        active.computeIfAbsent(chunkId, ignored -> new HashMap<>()).put(key, display);
    }
}
