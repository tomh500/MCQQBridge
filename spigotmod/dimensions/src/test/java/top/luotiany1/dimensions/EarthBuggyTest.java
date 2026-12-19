package top.luotiany1.dimensions;

import java.nio.file.Files;
import java.nio.file.Path;

public final class EarthBuggyTest {
    private static void check(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }

    public static void main(String[] args) throws Exception {
        String catalog = Files.readString(Path.of("src/main/resources/compatibility-items.csv"));
        for (int modules = 0; modules <= 3; modules++) {
            String model = EarthBuggy.outputId(modules);
            check(EarthBuggy.capacity(model) == 18 * modules, "cargo");
            check(catalog.contains("," + model + ","), model);
            var bill = EarthBuggy.requirements(modules);
            check(bill.get("legacy_heavy_plating_tier1") == 11, "plating");
            check(bill.get("legacy_buggy_material_seat") == 1, "seat");
            check(bill.get("legacy_buggy_material_wheel") == 4, "wheels");
            check(bill.get("legacy_buggy_material_storage") == modules, "modules");
            for (String id : bill.keySet()) check(catalog.contains("," + id + ","), id);
        }
        check(EarthBuggy.capacity(null) == -1 && EarthBuggy.capacity("legacy_moon_buggy_72cargo") == -1, "unknown");
        check(EarthBuggy.TANK == 1000, "tank");
        check(EarthBuggy.interval(0) == 0 && EarthBuggy.interval(.25) == 9, "fuel");
        double forward = 0, reverse = 0;
        for (int tick = 1; tick <= 1000; tick++) {
            forward = EarthBuggy.speed(forward, 1);
            reverse = EarthBuggy.speed(reverse, -1);
            check(forward > 0 && forward <= .5 && forward == -reverse, "acceleration");
        }
        check(forward > .48 && EarthBuggy.speed(forward, 0) < forward, "coasting");
        System.out.println("Buggy manufacturing, storage, fuel interval and driving checks passed");
    }
}
