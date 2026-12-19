package top.luotiany1.dimensions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.inventory.ItemStack;
import top.luotiany1.dimensions.EarthTreasureTest.Stack;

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
        ConfigurationSerialization.registerClass(Stack.class);
        try {
            for (int size : new int[]{18, 36, 54}) {
                var hold = new ItemStack[size];
                check(EarthBuggy.encode(hold) == null, "empty cargo must allow recovery");
                int slot = size - 1;
                var expected = new Stack("wheel", 4);
                hold[slot] = expected.clone();
                var bytes = EarthBuggy.encode(hold);
                var loaded = EarthBuggy.decode(bytes, size);
                check(Arrays.equals(hold, loaded), "cargo roundtrip");
                check(EarthBuggy.decode(bytes, size - 1) == null, "smaller buggy");
                var bag = new ItemStack[1];
                check(!EarthBuggy.move(loaded, slot, new Stack("seat", 4), bag, 1), "changed type");
                check(EarthBuggy.move(loaded, slot, expected, bag, 1), "single transfer");
                check(!EarthBuggy.move(loaded, slot, expected, bag, 1), "stale quantity");
                check(!EarthBuggy.move(loaded, size, expected, bag, 1), "out-of-bounds slot");
                check(loaded[slot].getAmount() == 3 && bag[0].getAmount() == 1, "conservation");
                check(EarthBuggy.move(bag, 0, bag[0].clone(), loaded, Integer.MAX_VALUE), "return");
                check(Arrays.equals(loaded, hold) && bag[0] == null, "all goods returned");
            }
            check(EarthBuggy.decode("0: corrupt".getBytes(java.nio.charset.StandardCharsets.UTF_8), 18) == null,
                    "unreadable cargo must not be overwritten");
        } finally {
            ConfigurationSerialization.unregisterClass(Stack.class);
        }
        System.out.println("Buggy manufacturing, storage, fuel interval and driving checks passed");
    }
}
