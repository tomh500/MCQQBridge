package top.luotiany1.dimensions;

import java.lang.reflect.Proxy;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;

public final class FlightRecoveryTest {
    public static void main(String[] args) {
        var point = new FlightRecovery(UUID.randomUUID(), -12.5, 64.4, 90.5, 180, -20);
        assert point.equals(FlightRecovery.decode(point.encode()));
        assert FlightRecovery.decode(null) == null;
        for (String bad : new String[]{"", "invalid,1,2,3,4,5", point.world() + ",1,2,3,4",
                point.world() + ",NaN,2,3,4,5", point.world() + ",1,Infinity,3,4,5",
                point.world() + ",1,2,3,4,-Infinity", point.world() + ",1,2,3,4,5,6"}) {
            assert FlightRecovery.decode(bad) == null : bad;
        }
        var earth = world(point.world());
        var pad = point.location(earth);
        assert point.equals(FlightRecovery.at(pad));
        assert point.location(null) == null;
        assert point.location(world(UUID.randomUUID())) == null;
        for (double y : new double[]{-65, 320, 1200, 1e30}) {
            assert new FlightRecovery(point.world(), 0, y, 0, 0, 0).location(earth) == null;
        }
        assert new FlightRecovery(point.world(), -30_000_000, 70, 0, 0, 0).location(earth) == null;
        assert new FlightRecovery(point.world(), 0, 70, 30_000_000, 0, 0).location(earth) == null;
        var spawn = new Location(earth, 0, 70, 0);
        var nearby = pad.clone().add(2, 0, 0);
        assert FlightRecovery.destination(pad, () -> { throw new AssertionError(); }, p -> nearby) == nearby;
        assert FlightRecovery.destination(pad, () -> spawn, p -> p == pad ? null : p) == spawn;
        assert FlightRecovery.destination(null, () -> spawn, p -> p) == spawn;
        assert FlightRecovery.destination(pad, () -> spawn, p -> null) == null;
        assert FlightRecovery.destination(null, () -> null, p -> { throw new AssertionError(); }) == null;
        descent(earth, point);
        System.out.println("PASS persisted flight recovery, blocked pads, fallback, parachute disconnect and touchdown");
    }

    private static void descent(World earth, FlightRecovery point) {
        var key = new NamespacedKey("shenggaladimensions", "flight_recovery");
        class Pilot {
            boolean online = true, dead, grounded, inWater;
            World current = earth;
            String checkpoint = point.encode();
            final PersistentDataContainer data = (PersistentDataContainer) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[]{PersistentDataContainer.class},
                    (proxy, method, args) -> {
                        assert method.getName().equals("remove") && key.equals(args[0]);
                        checkpoint = null;
                        return null;
                    });
            final Player player = (Player) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{Player.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "isOnline" -> online;
                        case "isDead" -> dead;
                        case "getWorld" -> current;
                        case "isOnGround" -> grounded;
                        case "isInWater" -> inWater;
                        case "getPersistentDataContainer" -> data;
                        default -> throw new AssertionError(method);
                    });
        }
        var pilot = new Pilot();
        for (int tick = 0; tick < 500; tick++) {
            assert !FlightRecovery.endDescent(pilot.player, earth, key);
            assert pilot.checkpoint != null;
        }
        pilot.online = false;
        assert FlightRecovery.endDescent(pilot.player, earth, key);
        assert point.equals(FlightRecovery.decode(pilot.checkpoint));
        for (int exit = 0; exit < 4; exit++) {
            var landed = new Pilot();
            switch (exit) {
                case 0 -> landed.grounded = true;
                case 1 -> landed.inWater = true;
                case 2 -> landed.dead = true;
                case 3 -> landed.current = world(UUID.randomUUID());
            }
            assert FlightRecovery.endDescent(landed.player, earth, key);
            assert landed.checkpoint == null;
        }
    }

    private static World world(UUID id) {
        return (World) Proxy.newProxyInstance(World.class.getClassLoader(), new Class<?>[]{World.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUID" -> id;
                    case "getMinHeight" -> -64;
                    case "getMaxHeight" -> 320;
                    default -> throw new AssertionError(method);
                });
    }
}
