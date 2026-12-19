package top.luotiany1.dimensions;

import java.lang.reflect.Proxy;
import top.luotiany1.mcqq.crossplay.GalCanvas;
import org.bukkit.Material;
import org.bukkit.block.data.Bisected.Half;
import org.bukkit.block.data.type.TrapDoor;

public final class RocketPlatformTest {
    public static void main(String[] args) {
        var targets = RocketPlatform.Target.ALL;
        check(targets.size() == 16);
        check(targets.get(0) == RocketPlatform.Target.MOON && targets.get(1) == RocketPlatform.Target.EARTH);
        var menu = new top.luotiany1.mcqq.crossplay.GalMenu("星空图", "", RocketPlatform.Target.BUTTONS,
                RocketPlatform.Target.MAP);
        var view = new GalCanvas.View(menu.canvas);
        var icons = new java.util.HashSet<Integer>();
        var rows = new java.util.HashMap<Integer, Integer>();
        var painter = new GalCanvas.Painter() {
            boolean overview = true;
            public void fill(int x, int y, int width, int height, int argb) {}
            public void label(int button, int x, int y) {
                if (button >= 0 && x < 100) rows.put(button, y + 4);
            }
            public void icon(int button, int x, int y, int size) {
                if (overview || button == RocketPlatform.Target.MOON.ordinal()
                        || button == RocketPlatform.Target.SPACE_STATION.ordinal()
                        || button >= RocketPlatform.Target.IO.ordinal()) {
                    check(x >= 100 && y >= 22 && x + size <= 800 && y + size <= 450);
                }
                icons.add(button);
            }
        };
        view.render(800, 450, 0, 0, painter);
        check(icons.size() == 10 && rows.size() == 16);
        check(!icons.contains(RocketPlatform.Target.MOON.ordinal()));
        check(!icons.contains(RocketPlatform.Target.IO.ordinal()));
        painter.overview = false;
        for (var planet : java.util.List.of(RocketPlatform.Target.EARTH, RocketPlatform.Target.JUPITER)) {
            var focus = new GalCanvas.View(menu.canvas);
            focus.render(800, 450, 0, 0, painter);
            for (int click = 0; click < 2; click++) {
                int y = rows.get(planet.ordinal());
                focus.press(50, y);
                check(focus.release(50, y) == -1);
            }
            icons.clear();
            focus.render(800, 450, 0, 0, painter);
            for (var moon : java.util.List.of(RocketPlatform.Target.MOON, RocketPlatform.Target.SPACE_STATION))
                check(icons.contains(moon.ordinal()) == (planet == RocketPlatform.Target.EARTH));
            for (var moon : java.util.List.of(RocketPlatform.Target.IO, RocketPlatform.Target.EUROPA,
                    RocketPlatform.Target.GANYMEDE, RocketPlatform.Target.CALLISTO))
                check(icons.contains(moon.ordinal()) == (planet == RocketPlatform.Target.JUPITER));
        }
        for (int i = 0; i < 16; i++) {
            view.press(50, rows.get(i));
            check(view.release(50, rows.get(i)) == -1);
            view.press(750, 10);
            check(view.release(750, 10) == i);
        }
        view.scroll(450, 240, 2);
        view.press(450, 240);
        view.drag(510, 260);
        check(view.release(510, 260) == -1);
        check(menu.buttons.stream().map(button -> button.texture).distinct().count() == targets.size());
        check(menu.buttons.get(2).texture.endsWith("/starmap/space_station.png"));
        for (int i = 0; i < targets.size(); i++) {
            check(targets.get(i).detail.isEmpty() == (i < 2));
            check(RocketPlatform.Target.ICONS.get(i) == targets.get(i).icon);
        }
        check(RocketPlatform.PAD_HEIGHT == .1875);
        check(RocketPlatform.exhaustY(180, 0) == 178);
        check(RocketPlatform.exhaustY(502.5, 2.5) == 498);
        check(RocketPlatform.ascentPercent(64, 50) == 0);
        check(RocketPlatform.ascentPercent(64, 632) == 50);
        check(RocketPlatform.ascentPercent(64, 1199.99) == 99);
        check(RocketPlatform.ascentPercent(64, 1200) == 100);
        check(RocketPlatform.ascentSeconds(180, 1200) == 0);
        for (int start : new int[]{-64, 64, 319}) {
            double y = start + RocketPlatform.ROCKET_BASE;
            int duration = 0;
            while (y < 1200) y += Math.min(++duration / 150.0, 1.0) + .08;
            y = start + RocketPlatform.ROCKET_BASE;
            for (int tick = 1; tick <= duration; tick++) {
                check(RocketPlatform.ascentSeconds(tick, y) == (duration - tick + 20) / 20);
                y += RocketPlatform.ascentSpeed(tick);
            }
            check(y >= 1200);
        }
        check(RocketPlatform.tierOne("core_rocket_tier1"));
        check(RocketPlatform.tierOne("legacy_rocket_tier1"));
        check(RocketPlatform.tierOne("legacy_rocket_tier1_prefueled"));
        check(!RocketPlatform.tierOne(null));
        check(!RocketPlatform.tierOne("legacy_rocket_tier2"));
        for (int capacity : new int[]{18, 36, 54}) {
            String id = "legacy_rocket_tier1_" + capacity + "cargo";
            check(RocketPlatform.tierOne(id));
            check(RocketPlatform.tierOneName(id).contains(String.valueOf(capacity)));
        }
        check(RocketPlatform.restoredFuel(true, 0, 1000) == 1000);
        check(RocketPlatform.restoredFuel(false, -1, 1000) == 0);
        check(RocketPlatform.restoredFuel(false, 2000, 1000) == 1000);
        int remaining = RocketPlatform.restoredFuel(false, 507, 1000);
        for (int tick = -400; tick <= 1100; tick++) {
            if (RocketPlatform.burnTick(tick)) remaining--;
            if (tick <= 2) check(remaining == 507);
        }
        check(RocketPlatform.restoredFuel(false, remaining, 1000) == 141);
        check(RocketPlatform.padCarrier(Material.POLISHED_DEEPSLATE));
        check(RocketPlatform.padCarrier(Material.IRON_TRAPDOOR));
        check(!RocketPlatform.padCarrier(Material.OAK_TRAPDOOR));
        check(!RocketPlatform.padCarrier(Material.SMOOTH_STONE));
        for (int y = -64; y < 320; y++) {
            check(RocketPlatform.padY(y + 1.0) == y);
            check(RocketPlatform.padY(y + RocketPlatform.PAD_HEIGHT) == y);
        }
        for (int mask = 0; mask < 8; mask++) {
            Object[] state = {(mask & 1) != 0 ? Half.TOP : Half.BOTTOM, (mask & 2) != 0, (mask & 4) != 0};
            TrapDoor door = (TrapDoor) Proxy.newProxyInstance(TrapDoor.class.getClassLoader(),
                    new Class<?>[]{TrapDoor.class}, (proxy, method, params) -> switch (method.getName()) {
                        case "getHalf" -> state[0];
                        case "isPowered" -> state[1];
                        case "isOpen" -> state[2];
                        case "setHalf" -> state[0] = params[0];
                        case "setPowered" -> state[1] = params[0];
                        case "setOpen" -> state[2] = params[0];
                        default -> throw new AssertionError(method);
                    });
            check(CatalogBlocks.flatten(door) == (mask != 0));
            check(door.getHalf() == Half.BOTTOM && !door.isOpen() && !door.isPowered());
            check(!CatalogBlocks.flatten(door));
        }
        System.out.println("PASS launch pad carriers, ascent timing, star map and eight trapdoor states");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
