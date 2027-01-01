package top.luotiany1.dimensions;

import java.util.Arrays;
import top.luotiany1.dimensions.EarthMachines.Machine;

public final class EarthMachinesTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    public static void main(String[] args) {
        for (Machine machine : Machine.values()) {
            int length = switch (machine) {
                case PRESS, ELECTRIC -> 9;
                case FURNACE, ARC -> 1;
                case CIRCUIT -> 5;
                case NASA -> 17;
                case NASA_T2 -> 21;
            };
            check(machine.inputs.length == length);
            check(Arrays.stream(machine.inputs).distinct().count() == length);
            check(Arrays.stream(machine.inputs).allMatch(i -> i >= 0 && i < 54 && machine.editable(i)));
            check(!machine.editable(EarthMachines.START) && !machine.editable(EarthMachines.HELP));
            check(!machine.editable(-999) && !machine.editable(54));
            check(Arrays.stream(machine.inputs).noneMatch(i -> machine == Machine.PRESS && i == EarthMachines.FUEL));
        }
        check(EarthMachines.doubles("earth_tin_ore", "legacy_ingot_tin"));
        check(EarthMachines.doubles("raw_iron", "iron_ingot"));
        check(!EarthMachines.doubles("legacy_tin_canister", "legacy_ingot_tin"));
        check(!EarthMachines.doubles("moon_cheese_ore", "core_cheese_curd"));
        check(Machine.FURNACE.energy == Machine.FURNACE.ticks * 45);
        check(Machine.ARC.energy == Machine.ARC.ticks * 60);
        String[] parts = new String[17];
        parts[0] = "legacy_rocket_nose_cone";
        Arrays.fill(parts, 1, 9, "legacy_heavy_plating_tier1");
        Arrays.fill(parts, 9, 14, "legacy_rocket_fins");
        parts[11] = "legacy_rocket_engine_tier1";
        check(EarthMachines.rocket(new String[16]) == null);
        for (int i = 0; i < 14; i++) {
            var missing = parts.clone();
            missing[i] = null;
            check(EarthMachines.rocket(missing) == null);
            missing[i] = "minecraft:paper";
            check(EarthMachines.rocket(missing) == null);
        }
        for (int mask = 0; mask < 8; mask++) {
            for (int i = 0; i < 3; i++) parts[14 + i] = (mask & (1 << i)) == 0 ? null : "minecraft:chest";
            String variant = switch (Integer.bitCount(mask)) {
                case 0 -> "";
                case 1 -> "_18cargo";
                case 2 -> "_36cargo";
                default -> "_54cargo";
            };
            check(("legacy_rocket_tier1" + variant).equals(EarthMachines.rocket(parts)));
        }
        parts[16] = "minecraft:trapped_chest";
        check(EarthMachines.rocket(parts) == null);
        check(EarthMachines.rocket(new String[20], true) == null);
        String[] second = new String[21];
        second[0] = "legacy_rocket_nose_cone";
        Arrays.fill(second, 1, 11, "legacy_reinforced_plate_t2");
        Arrays.fill(second, 11, 18, "legacy_rocket_fins");
        second[11] = second[15] = "legacy_rocket_booster_tier1";
        second[14] = "legacy_rocket_engine_tier1";
        for (int i = 0; i < 18; i++) {
            var invalid = second.clone();
            invalid[i] = null;
            check(EarthMachines.rocket(invalid, true) == null);
            invalid[i] = "legacy_heavy_plating_tier1";
            check(EarthMachines.rocket(invalid, true) == null);
        }
        for (int mask = 0; mask < 8; mask++) {
            for (int i = 0; i < 3; i++) second[18 + i] = (mask & (1 << i)) == 0 ? null : "minecraft:chest";
            check(EarthMachines.rocket(second, false) == null);
            String variant = switch (Integer.bitCount(mask)) {
                case 0 -> "";
                case 1 -> "_18cargo";
                case 2 -> "_36cargo";
                default -> "_54cargo";
            };
            check(("legacy_rocket_tier2" + variant).equals(EarthMachines.rocket(second, true)));
        }
        second[20] = "minecraft:trapped_chest";
        check(EarthMachines.rocket(second, true) == null);
        System.out.println("Machine layouts, component validation, schematic gating and 16 rocket cargo patterns passed");
    }
}
