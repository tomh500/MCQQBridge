package top.luotiany1.dimensions;

import java.util.List;
import java.util.UUID;

final class DisplayRangePolicy {
    static final double RADIUS = 96;

    record Observer(UUID world, double x, double y, double z) {}

    static boolean managed(String id) {
        return "earth_tin_ore".equals(id) || "earth_aluminum_ore".equals(id)
                || "earth_silicon_ore".equals(id) || "unrefined_feedstock".equals(id);
    }

    static boolean visible(UUID world, double x, double y, double z, List<Observer> observers) {
        for (var observer : observers) {
            if (!world.equals(observer.world())) continue;
            double dx = x - observer.x(), dy = y - observer.y(), dz = z - observer.z();
            if (dx * dx + dy * dy + dz * dz <= RADIUS * RADIUS) return true;
        }
        return false;
    }
}
