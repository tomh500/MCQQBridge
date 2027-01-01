package top.luotiany1.dimensions;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Openable;

/** A vent starts immediately above its sealer. Unknown space always fails closed. */
final class OxygenRoom {
    static final int LIMIT = 1250;
    record Cell(int x, int y, int z) {
        Cell offset(BlockFace face) {
            return new Cell(x + face.getModX(), y + face.getModY(), z + face.getModZ());
        }
    }
    enum Kind { OPEN, WALL, UNKNOWN }

    static Set<Cell> scan(Cell vent, Function<Cell, Kind> classify) {
        if (classify.apply(vent) != Kind.OPEN) return Set.of();
        var volume = new HashSet<Cell>();
        var visited = new HashSet<Cell>();
        var queue = new ArrayDeque<Cell>();
        queue.add(vent);
        volume.add(vent);
        visited.add(vent);
        while (!queue.isEmpty()) {
            Cell cell = queue.remove();
            for (var face : EarthOxygen.SIDES) {
                Cell next = cell.offset(face);
                if (!visited.add(next)) continue;
                Kind kind = classify.apply(next);
                if (kind == Kind.UNKNOWN) return Set.of();
                if (kind == Kind.WALL) continue;
                if (volume.size() >= LIMIT) return Set.of();
                volume.add(next);
                queue.add(next);
            }
        }
        return volume;
    }

    static Kind conduit(String id) {
        if (id != null && id.startsWith("sealed_")) return Kind.WALL;
        return EarthOxygen.pipe(id) || EarthPower.tier(id) != 0 ? Kind.OPEN : null;
    }

    static Set<Cell> scan(Block origin, CatalogBlocks catalog) {
        var world = origin.getWorld();
        return scan(new Cell(origin.getX(), origin.getY() + 1, origin.getZ()), cell -> {
            if (cell.y < world.getMinHeight() || cell.y >= world.getMaxHeight()
                    || !world.isChunkLoaded(cell.x >> 4, cell.z >> 4)) return Kind.UNKNOWN;
            Block block = world.getBlockAt(cell.x, cell.y, cell.z);
            var material = block.getType();
            if (material.isAir()) return Kind.OPEN;
            Kind conduit = conduit(catalog.idAt(block));
            if (conduit != null) return conduit;
            if (material.isOccluding() || material.name().endsWith("GLASS")) return Kind.WALL;
            if (block.getBlockData() instanceof Openable door && !door.isOpen()
                    && material.name().endsWith("DOOR")) return Kind.WALL;
            return Kind.OPEN;
        });
    }

    // Hundredths of a block avoid rounding drift at the activation and radius limits.
    static int radius(int size, boolean supplied, int ticks) {
        return Math.clamp(size + (supplied ? ticks : -10 * ticks), 0, 1000);
    }

    static boolean inside(int radius, double dx, double dy, double dz) {
        return radius >= 100 && (dx * dx + dy * dy + dz * dz) * 10000 < radius * radius;
    }
}
