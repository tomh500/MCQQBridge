package top.luotiany1.dimensions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import top.luotiany1.dimensions.EarthRecipeBook.Plan;

public final class EarthRecipeBookTest {
    private static void check(boolean ok, Object message) {
        if (!ok) throw new AssertionError(message);
    }

    private static String[] layout(Plan plan) {
        String[] slots = new String[9];
        if (plan.shape().isEmpty()) {
            for (int i = 0; i < plan.inputs().size(); i++) slots[i] = plan.inputs().get(i);
        } else {
            String[] rows = plan.shape().split("/");
            for (int y = 0; y < rows.length; y++) {
                check(rows[y].length() == rows[0].length(), plan);
                for (int x = 0; x < rows[y].length(); x++) {
                    char c = rows[y].charAt(x);
                    if (c != '.') slots[y * 3 + x] = plan.inputs().get(c - 'A');
                }
            }
        }
        return slots;
    }

    private static void survivalChain() {
        Set<String> available = new HashSet<>(Set.of("COPPER_INGOT", "legacy_ingot_tin",
                "legacy_ingot_aluminum", "legacy_raw_silicon", "WOOL", "IRON_INGOT", "IRON_BLOCK",
                "FURNACE", "LEVER", "STONE_BUTTON", "REDSTONE_TORCH", "DIAMOND", "REDSTONE",
                "REPEATER", "ANVIL", "COAL", "FLINT_AND_STEEL", "CRAFTING_TABLE", "GLASS", "STONE",
                "STRING", "GLASS_PANE", "STICK", "LEATHER", "CHEST", "SLIME_BALL"));
        int previous;
        do {
            previous = available.size();
            for (Plan plan : EarthRecipeBook.TABLE) {
                if (available.containsAll(plan.inputs())) available.add(plan.output());
            }
            if (available.contains("coal_generator") && available.contains("circuit_fabricator")) {
                for (Plan plan : EarthRecipeBook.CIRCUITS) {
                    if (available.containsAll(plan.inputs())) available.add(plan.output());
                }
            }
            if (available.contains("ingot_compressor")) {
                for (Plan plan : EarthRecipeBook.COMPRESSOR) {
                    if (available.containsAll(plan.inputs())) available.add(plan.output());
                }
            }
        } while (available.size() > previous);
        for (String id : List.of("flight_assembly_bench", "flight_platform_parts", "legacy_rocket_engine_tier1",
                "legacy_rocket_nose_cone", "legacy_rocket_fins", "legacy_heavy_plating_tier1",
                "liquid_processor", "legacy_liquid_canister_empty", "coal_generator", "electric_compressor",
                "asteroids_grapple", "legacy_thermal_helm", "legacy_thermal_chestplate", "legacy_thermal_leggings",
                "legacy_thermal_boots", "legacy_beam_core", "legacy_slimeling_cargo", "legacy_flag_american",
                "mars_carbon_fragments", "volatile_gas_duct", "legacy_standard_wrench", "legacy_heavy_duty_axe",
                "legacy_heavy_duty_pickaxe", "legacy_heavy_duty_sword", "legacy_heavy_duty_shovel", "legacy_heavy_duty_hoe")) {
            check(available.contains(id), "unreachable from Earth ores: " + id);
        }
        for (String id : List.of("flight_assembly_bench", "flight_platform_parts", "liquid_processor",
                "coal_generator", "ingot_compressor", "electric_compressor", "circuit_fabricator")) {
            var carrier = LunarBlockCatalog.find(id).orElseThrow().placedCarrier();
            check(carrier == (RocketPlatform.PAD_ID.equals(id) ? Material.IRON_TRAPDOOR : Material.SMOOTH_STONE), id);
        }
    }

    public static void main(String[] args) throws Exception {
        survivalChain();
        for (var entry : java.util.Map.of("INK_SAC", "black", "COCOA_BEANS", "brown",
                "LAPIS_LAZULI", "blue", "BONE_MEAL", "white").entrySet()) {
            String white = "legacy_parachute_white";
            String result = "legacy_parachute_" + entry.getValue();
            for (String dye : List.of(entry.getKey(), entry.getValue().toUpperCase(java.util.Locale.ROOT) + "_DYE")) {
                Plan plan = EarthRecipeBook.lookup(new String[]{dye, null, null, white});
                check(plan != null && plan.output().equals(result) && plan.amount() == 1, dye);
                check(EarthRecipeBook.lookup(new String[]{dye, null, null, "PAPER"}) == null, "carrier " + dye);
                check(EarthRecipeBook.lookup(new String[]{dye, null, null, "legacy_parachute_red"}) == null,
                        "only white parachutes can be dyed");
            }
        }
        String[] copper = new String[9];
        copper[0] = "COPPER_INGOT";
        copper[1] = "legacy_ingot_copper";
        check(EarthRecipeBook.machine(false, copper).output().equals("legacy_compressed_copper"), "mixed copper");
        java.util.Arrays.fill(copper, "COPPER_INGOT");
        check(EarthRecipeBook.lookup(copper) == null, "vanilla copper block must stay vanilla");
        Set<String> catalog = new HashSet<>(Set.of("WOOL", "pressure_hatch_controller"));
        for (String line : Files.readAllLines(Path.of("src/main/resources/compatibility-items.csv"))) {
            catalog.add(line.split(",")[1]);
        }
        for (var e : LunarBlockCatalog.entries()) catalog.add(e.id());
        for (Material material : Material.values()) catalog.add(material.name());
        for (var group : List.of(EarthRecipeBook.TABLE, EarthRecipeBook.FURNACE,
                EarthRecipeBook.COMPRESSOR, EarthRecipeBook.CIRCUITS)) {
            for (var plan : group) {
                check(catalog.contains(plan.output()) && catalog.containsAll(plan.inputs()), plan);
                if (group == EarthRecipeBook.CIRCUITS) {
                    String[] slots = plan.inputs().toArray(String[]::new);
                    check(EarthRecipeBook.machine(true, slots) == plan, plan);
                    slots[2] = "PAPER";
                    check(EarthRecipeBook.machine(true, slots) == null, plan);
                    continue;
                }
                String[] slots = layout(plan);
                check(plan.matches(slots), plan);
                if (group == EarthRecipeBook.COMPRESSOR) check(EarthRecipeBook.machine(false, slots) == plan, plan);
                if (group == EarthRecipeBook.TABLE) {
                    check(EarthRecipeBook.lookup(slots) == plan, plan);
                    for (var other : group) check(other == plan || !other.matches(slots), plan + " vs " + other);
                }
                slots[0] = "PAPER";
                check(!plan.matches(slots), plan);
            }
        }
        String[] plating = {null, null, null, "legacy_compressed_bronze", "legacy_compressed_aluminum",
                "legacy_compressed_steel", "legacy_compressed_bronze", "legacy_compressed_aluminum", "legacy_compressed_steel"};
        check(EarthRecipeBook.machine(false, plating).amount() == 2, "mirrored plating");
        String[] slabs = {"tin_decoration_1", "tin_decoration_1", "tin_decoration_1", null, null, null, null, null, null};
        check(EarthRecipeBook.lookup(slabs).output().equals("tin_trim_slab"), "tagged stone slab");
        slabs[0] = "SMOOTH_STONE";
        check(EarthRecipeBook.lookup(slabs) == null, "mixed carrier and tagged block");
        String[] cloth = {null, "BLUE_WOOL", null, "WHITE_WOOL", "REDSTONE", "LIME_WOOL", null, "RED_WOOL", null};
        check(EarthRecipeBook.lookup(cloth).output().equals("legacy_thermal_cloth"), "mixed wool");
        cloth[1] = "BLUE_CARPET";
        check(EarthRecipeBook.lookup(cloth) == null, "carpet is not wool");
        String[] hook = {"STRING", null, null, null, "STRING", "IRON_INGOT", null, "IRON_INGOT", "IRON_INGOT"};
        check(EarthRecipeBook.lookup(hook).output().equals("asteroids_grapple"), "mirrored grapple");
        for (String fuel : List.of("COAL", "CHARCOAL")) {
            Plan carbon = EarthRecipeBook.lookup(new String[]{null, fuel, null, null});
            check(carbon.output().equals("mars_carbon_fragments") && carbon.amount() == (fuel.equals("COAL") ? 8 : 4), fuel);
        }
        for (var plan : EarthRecipeBook.TABLE) {
            if (!plan.output().startsWith("legacy_heavy_duty_")) continue;
            String[] mirrored = layout(plan);
            for (int i = 0; i < 9; i += 3) {
                String left = mirrored[i];
                mirrored[i] = mirrored[i + 2];
                mirrored[i + 2] = left;
            }
            check(EarthRecipeBook.lookup(mirrored) == plan, plan);
        }
        check(EarthRecipeBook.CIRCUITS.stream().map(Plan::amount).toList().equals(List.of(9, 3, 1)), "yield");
        System.out.println("Verified table=" + EarthRecipeBook.TABLE.size() + ", furnace=" + EarthRecipeBook.FURNACE.size()
                + ", compressor=" + EarthRecipeBook.COMPRESSOR.size() + ", circuits=" + EarthRecipeBook.CIRCUITS.size());
    }
}
