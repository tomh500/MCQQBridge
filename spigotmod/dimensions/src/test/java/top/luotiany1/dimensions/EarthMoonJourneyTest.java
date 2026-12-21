package top.luotiany1.dimensions;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Reachability only: real mining, machine interaction and flight still need player acceptance. */
public final class EarthMoonJourneyTest {
    public static void main(String[] args) {
        Set<String> available = new HashSet<>();
        for (var ore : EarthOres.Ore.values()) {
            available.add(ore.harvest(false, 0, new java.util.Random(1)).id());
        }
        var plans = new java.util.ArrayList<>(EarthRecipeBook.TABLE);
        for (var ore : EarthOres.Ore.values()) if (ore != EarthOres.Ore.SILICON) {
            plans.add(new EarthRecipeBook.Plan("legacy_ingot_" + ore.metal, 1, "", List.of(ore.id)));
        }
        plans.addAll(EarthRecipeBook.FURNACE);
        boolean changed;
        do {
            changed = false;
            for (var plan : plans) if (ready(available, plan)) changed |= available.add(plan.output());
            if (available.contains("ingot_compressor")) {
                for (var plan : EarthRecipeBook.COMPRESSOR)
                    if (ready(available, plan)) changed |= available.add(plan.output());
            }
            if (available.containsAll(List.of("circuit_fabricator", "coal_generator", "aluminum_wire"))) {
                for (var plan : EarthRecipeBook.CIRCUITS)
                    if (ready(available, plan)) changed |= available.add(plan.output());
            }
        } while (changed);
        for (String needed : List.of("flight_assembly_bench", "flight_platform_parts",
                "legacy_rocket_nose_cone", "legacy_heavy_plating_tier1", "legacy_rocket_fins",
                "legacy_rocket_engine_tier1", "liquid_processor", "legacy_liquid_canister_empty",
                "propellant_transfer", "oxygen_compressor", "air_harvester",
                "legacy_oxygen_mask", "legacy_oxygen_gear", "legacy_oxygen_tank_light_empty",
                "legacy_parachute_white")) {
            assert available.contains(needed) : "Earth-to-Moon survival recipe is unreachable: " + needed;
        }
        for (int chests = 0; chests <= 3; chests++) {
            String[] parts = new String[EarthMachines.Machine.NASA.inputs.length];
            for (int i = 0; i < parts.length - 3; i++) {
                parts[i] = EarthMachines.rocketPart(false, i);
                assert available.contains(parts[i]) : parts[i];
            }
            for (int i = 14; i < 14 + chests; i++) parts[i] = "minecraft:chest";
            String rocket = EarthMachines.rocket(parts);
            assert RocketPlatform.tierOne(rocket) : rocket;
        }
        assert RocketPlatform.Target.ALL.containsAll(List.of(RocketPlatform.Target.MOON, RocketPlatform.Target.EARTH));
        System.out.println("PASS Earth-only recipe reachability, machine bootstrap, oxygen, fuel equipment and all tier-one rockets");
    }

    private static boolean ready(Set<String> available, EarthRecipeBook.Plan plan) {
        return plan.inputs().stream().allMatch(id -> Character.isUpperCase(id.charAt(0)) || available.contains(id));
    }
}
