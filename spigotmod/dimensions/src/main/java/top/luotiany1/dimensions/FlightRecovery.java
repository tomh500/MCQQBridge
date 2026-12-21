package top.luotiany1.dimensions;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;

/** A persisted launch point, independent of the temporary pilot seat. */
record FlightRecovery(UUID world, double x, double y, double z, float yaw, float pitch) {
    static FlightRecovery at(Location point) {
        point.checkFinite();
        return new FlightRecovery(point.getWorld().getUID(), point.getX(), point.getY(), point.getZ(),
                point.getYaw(), point.getPitch());
    }

    String encode() {
        return world + "," + x + "," + y + "," + z + "," + yaw + "," + pitch;
    }

    static FlightRecovery decode(String value) {
        if (value == null) return null;
        String[] parts = value.split(",", -1);
        if (parts.length != 6) return null;
        try {
            var point = new FlightRecovery(UUID.fromString(parts[0]), Double.parseDouble(parts[1]),
                    Double.parseDouble(parts[2]), Double.parseDouble(parts[3]),
                    Float.parseFloat(parts[4]), Float.parseFloat(parts[5]));
            if (!Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)
                    || !Float.isFinite(point.yaw) || !Float.isFinite(point.pitch)) return null;
            return point;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    Location location(World loadedWorld) {
        if (!world.equals(loadedWorld.getUID())) throw new IllegalArgumentException("Wrong recovery world");
        return new Location(loadedWorld, x, y, z, yaw, pitch);
    }
}
