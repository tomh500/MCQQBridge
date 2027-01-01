package top.luotiany1.dimensions;

import static top.luotiany1.dimensions.OxygenRoom.Kind.*;
import top.luotiany1.dimensions.OxygenRoom.Cell;

public final class OxygenRoomTest {
    public static void main(String[] args) {
        if (EarthOxygen.capacity("oxygen_storage_module") != 60000
                || EarthOxygen.capacity("air_regulator") != 10000
                || EarthOxygen.capacity("air_distributor") != 6000
                || EarthOxygen.capacity("oxygen_decompressor") != 1200) throw new AssertionError("capacity");
        for (String id : new String[]{"sealed_aluminum_wire", "sealed_heavy_aluminum_wire", "sealed_oxygen_pipe"}) {
            if (OxygenRoom.conduit(id) != WALL) throw new AssertionError(id);
        }
        for (String id : new String[]{"aluminum_wire", "heavy_aluminum_wire", "air_duct", "oxygen_pipe_red"}) {
            if (OxygenRoom.conduit(id) != OPEN) throw new AssertionError(id);
        }
        if (!EarthOxygen.pipe("sealed_oxygen_pipe") || EarthOxygen.pipe("sealed_aluminum_wire")) {
            throw new AssertionError("pipe transport");
        }
        var vent = new Cell(0, 0, 0);
        var room = OxygenRoom.scan(vent, c -> Math.abs(c.x()) <= 1 && Math.abs(c.y()) <= 1
                && Math.abs(c.z()) <= 1 ? OPEN : WALL);
        if (room.size() != 27 || !room.contains(new Cell(-1, -1, -1))) throw new AssertionError("room");
        if (!OxygenRoom.scan(vent, c -> WALL).isEmpty()
                || !OxygenRoom.scan(vent, c -> c.equals(vent) ? OPEN : UNKNOWN).isEmpty()
                || !OxygenRoom.scan(vent, c -> OPEN).isEmpty()) throw new AssertionError("unsafe vent");
        for (int size : new int[]{1250, 1251}) {
            var tunnel = OxygenRoom.scan(vent, c -> c.y() == 0 && c.z() == 0
                    && c.x() >= 0 && c.x() < size ? OPEN : WALL);
            if (tunnel.size() != (size == 1250 ? size : 0)) throw new AssertionError("limit");
        }
        int size = 0;
        for (int i = 0; i < 110; i++) size = OxygenRoom.radius(size, true, 10);
        if (size != 1000 || OxygenRoom.inside(size, 6, 0, 8) || !OxygenRoom.inside(size, 6, 0, 7)
                || OxygenRoom.inside(99, 0, 0, 0) || OxygenRoom.radius(size, false, 10) != 900
                || OxygenRoom.radius(20, false, 10) != 0) throw new AssertionError("bubble");
        System.out.println("PASS oxygen module capacities, sealed conduits, room limits, leak and bubble");
    }
}
