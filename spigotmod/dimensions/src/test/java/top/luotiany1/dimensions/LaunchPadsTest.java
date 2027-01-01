package top.luotiany1.dimensions;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class LaunchPadsTest {
    private record Cell(int x, int z) {}
    private static final Cell CENTER = new Cell(1, 1);
    private static final Cell CORNER = new Cell(0, 0);

    private static final class Grid extends LaunchPads<Cell> {
        final Set<Cell> parts = new HashSet<>();
        final Map<Cell, Byte> links = new HashMap<>();
        Cell missing;
        Grid(int width) {
            for (int x = 0; x < width; x++) for (int z = 0; z < 3; z++) parts.add(new Cell(x, z));
        }
        Cell relative(Cell cell, int dx, int dz) { return new Cell(cell.x + dx, cell.z + dz); }
        boolean loaded(Cell cell) { return !cell.equals(missing); }
        boolean part(Cell cell) { check(loaded(cell)); return parts.contains(cell); }
        Byte link(Cell cell) { check(loaded(cell)); return links.get(cell); }
        void link(Cell cell, Byte value) {
            check(loaded(cell));
            if (value == null) links.remove(cell);
            else links.put(cell, value);
        }
        void remove(Cell cell) { check(parts.remove(cell)); }
    }

    public static void main(String[] args) {
        for (Cell clicked : new Grid(3).parts) {
            var grid = new Grid(3);
            grid.parts.remove(clicked);
            for (var cell : grid.parts) check(grid.center(cell) == null);
            grid.parts.add(clicked);
            check(CENTER.equals(grid.center(clicked)));
            for (var cell : grid.parts) check(CENTER.equals(grid.center(cell)));
            check(grid.canBreak(clicked));
            grid.parts.remove(clicked);
            check(grid.dismantle(clicked) == 9 && grid.parts.isEmpty() && grid.links.isEmpty());
            check(grid.dismantle(clicked) == 1);
        }

        var adjacent = new Grid(6);
        check(CENTER.equals(adjacent.center(CORNER)));
        check(new Cell(4, 1).equals(adjacent.center(new Cell(3, 1))));
        adjacent.parts.remove(CORNER);
        check(adjacent.dismantle(CORNER) == 9 && adjacent.parts.size() == 9);
        check(new Cell(4, 1).equals(adjacent.center(new Cell(3, 1))));

        var legacy = new Grid(4);
        Cell deployed = new Cell(2, 1);
        legacy.occupied = deployed::equals;
        check(legacy.center(CORNER) == null);
        check(deployed.equals(legacy.center(CENTER)));
        check(!legacy.canBreak(CENTER));
        check(legacy.dismantle(CENTER) == 1 && legacy.parts.size() == 12);

        var border = new Grid(3);
        check(CENTER.equals(border.center(CORNER)));
        border.missing = new Cell(2, 2);
        check(border.center(CORNER) == null && !border.canBreak(CORNER));
        check(border.links.size() == 9);
        border.parts.remove(border.missing);
        border.missing = null;
        check(border.center(CORNER) == null && border.links.isEmpty());
        check(border.canBreak(CORNER) && border.dismantle(CORNER) == 1 && border.parts.size() == 8);
        System.out.println("LaunchPadsTest passed");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
