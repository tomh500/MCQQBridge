package top.luotiany1.dimensions;

import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** Both the in-flight checkpoint and the lunar return point use this format. */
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
        if (loadedWorld == null || !world.equals(loadedWorld.getUID())
                || Math.abs(x) >= 30_000_000 || Math.abs(z) >= 30_000_000
                || y < loadedWorld.getMinHeight() || y >= loadedWorld.getMaxHeight()) return null;
        return new Location(loadedWorld, x, y, z, yaw, pitch);
    }

    static Location destination(Location origin, Supplier<Location> fallback, Function<Location, Location> safe) {
        Location target = origin == null ? null : safe.apply(origin);
        if (target != null) return target;
        Location spawn = fallback.get();
        return spawn == null ? null : safe.apply(spawn);
    }

    static boolean endDescent(Player player, World earth, NamespacedKey checkpoint) {
        if (!player.isOnline()) return true;
        if (!player.isDead() && player.getWorld() == earth && !player.isOnGround() && !player.isInWater()) {
            return false;
        }
        player.getPersistentDataContainer().remove(checkpoint);
        return true;
    }
}
