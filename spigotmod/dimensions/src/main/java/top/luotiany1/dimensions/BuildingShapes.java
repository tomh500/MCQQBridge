package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected.Half;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.Wall;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.meta.ItemMeta;

final class BuildingShapes implements Listener {
    private static final List<BlockFace> SIDES = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
    private final LinkedHashSet<Block> pending = new LinkedHashSet<>();
    private final DimensionPlugin plugin;
    private final CatalogDisplays displays;

    private BuildingShapes(DimensionPlugin plugin, CatalogDisplays displays) {
        this.plugin = plugin;
        this.displays = displays;
    }

    static void register(DimensionPlugin plugin, CatalogDisplays displays) {
        Bukkit.getPluginManager().registerEvents(new BuildingShapes(plugin, displays), plugin);
    }

    static boolean supports(String id) {
        return id != null && (id.endsWith("_stairs") || id.endsWith("_wall") || id.endsWith("_slab"));
    }

    static void configure(ItemMeta meta, BlockData state, String id) {
        if (!supports(id)) return;
        var flags = new ArrayList<Boolean>(10);
        if (state instanceof Stairs stair) {
            flags.addAll(stairFlags(stair.getFacing(), stair.getHalf(), stair.getShape()));
        } else if (state instanceof Slab slab) {
            flags.add(slab.getType() != Slab.Type.TOP);
            flags.add(slab.getType() != Slab.Type.BOTTOM);
        } else if (state instanceof Wall wall) {
            flags.add(wall.isUp());
            for (var face : SIDES) {
                var height = wall.getHeight(face);
                flags.add(height == Wall.Height.LOW);
                flags.add(height == Wall.Height.TALL);
            }
        } else return;
        var data = meta.getCustomModelDataComponent();
        data.setFlags(flags);
        meta.setCustomModelDataComponent(data);
        meta.setItemModel(new NamespacedKey(LunarBlockCatalog.NAMESPACE, "building/" + id));
    }

    static List<Boolean> stairFlags(BlockFace facing, Half half, Stairs.Shape shape) {
        // Compass-ordered quadrants NW, NE, SE, SW. Relative to north, the raised half is NW + NE.
        int mask = switch (shape) {
            case STRAIGHT -> 3;
            case INNER_LEFT -> 11;
            case INNER_RIGHT -> 7;
            case OUTER_LEFT -> 1;
            case OUTER_RIGHT -> 2;
        };
        int rotation = SIDES.indexOf(facing);
        var result = new ArrayList<Boolean>(10);
        result.add(half == Half.BOTTOM);
        result.add(half == Half.TOP);
        for (int layer = 0; layer <= 1; layer++) {
            for (int quadrant = 0; quadrant < 4; quadrant++) {
                int relative = (quadrant - rotation) & 3;
                result.add(!result.get(layer) && (mask & (1 << relative)) != 0);
            }
        }
        return result;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void placed(BlockPlaceEvent event) {
        if (event.canBuild()) changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void broken(BlockBreakEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void physics(BlockPhysicsEvent event) {
        if (carrier(event.getBlock().getType())) queue(event.getBlock());
    }

    private static boolean carrier(Material type) {
        return switch (type) {
            case POLISHED_TUFF_WALL, SMOOTH_STONE_SLAB, WAXED_CUT_COPPER_STAIRS,
                    WAXED_EXPOSED_CUT_COPPER_STAIRS, TUFF_BRICK_STAIRS, POLISHED_TUFF_STAIRS,
                    RED_SANDSTONE_STAIRS, POLISHED_GRANITE_STAIRS -> true;
            default -> false;
        };
    }

    private void changed(Block origin) {
        queue(origin);
        var world = origin.getWorld();
        for (var face : SIDES) {
            if (world.isChunkLoaded((origin.getX() + face.getModX()) >> 4, (origin.getZ() + face.getModZ()) >> 4)) {
                queue(origin.getRelative(face));
            }
        }
        if (origin.getY() > world.getMinHeight()) queue(origin.getRelative(BlockFace.DOWN));
    }

    private void queue(Block block) {
        if (!carrier(block.getType()) || !supports(plugin.earthBlocks().idAt(block))) return;
        if (pending.add(block) && pending.size() == 1) Bukkit.getScheduler().runTask(plugin, this::refresh);
    }

    private void refresh() {
        for (int n = Math.min(64, pending.size()); n > 0; n--) {
            var block = pending.removeFirst();
            if (!block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) continue;
            String id = plugin.earthBlocks().idAt(block);
            if (supports(id)) displays.update(block, CatalogBlocks.markerKey(plugin, block),
                    LunarBlockCatalog.find(id).orElseThrow());
        }
        if (!pending.isEmpty()) Bukkit.getScheduler().runTask(plugin, this::refresh);
    }
}
