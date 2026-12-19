package top.luotiany1.dimensions;

import java.util.List;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected.Half;
import org.bukkit.block.data.type.Stairs.Shape;

public final class BuildingShapesTest {
    public static void main(String[] args) {
        var sides = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
        for (var side : sides) for (var half : Half.values()) for (var shape : Shape.values()) {
            var flags = BuildingShapes.stairFlags(side, half, shape);
            assert flags.size() == 10;
            assert flags.get(0) == (half == Half.BOTTOM);
            assert flags.get(1) == (half == Half.TOP);
            for (int q = 0; q < 4; q++) {
                int x = q == 1 || q == 2 ? 1 : -1;
                int z = q >= 2 ? 1 : -1;
                boolean forward = x * side.getModX() + z * side.getModZ() > 0;
                boolean left = x * side.getModZ() - z * side.getModX() > 0;
                boolean filled = switch (shape) {
                    case STRAIGHT -> forward;
                    case INNER_LEFT -> forward || left;
                    case INNER_RIGHT -> forward || !left;
                    case OUTER_LEFT -> forward && left;
                    case OUTER_RIGHT -> forward && !left;
                };
                assert flags.get(2 + q) == (half == Half.TOP && filled);
                assert flags.get(6 + q) == (half == Half.BOTTOM && filled);
            }
        }
        assert !BuildingShapes.supports(null);
        assert !BuildingShapes.supports("orbital_slab_double");
        assert LunarBlockCatalog.entries().stream().filter(e -> BuildingShapes.supports(e.id())).count() == 20;
        System.out.println("PASS 40 stair states and 20 building identities");
    }
}
