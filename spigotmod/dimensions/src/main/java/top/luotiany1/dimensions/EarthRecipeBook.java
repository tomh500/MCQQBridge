package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Uppercase ingredient IDs are vanilla. A blank pattern denotes a shapeless recipe. */
final class EarthRecipeBook {
    record Plan(String output, int amount, String shape, List<String> inputs) {
        boolean matches(String[] slots) {
            if (shape.isEmpty()) {
                var remaining = new ArrayList<>(inputs);
                for (String id : slots) {
                    if (id != null && !remaining.remove(id)
                            && !("legacy_ingot_copper".equals(id) && remaining.remove("COPPER_INGOT"))) return false;
                }
                return remaining.isEmpty();
            }
            int width = slots.length == 9 ? 3 : 2;
            String[] rows = shape.split("/");
            int columns = rows[0].length();
            for (int top = 0; top <= width - rows.length; top++) {
                for (int left = 0; left <= width - columns; left++) {
                    for (int mirror = 0; mirror < 2; mirror++) {
                        boolean correct = true;
                        for (int i = 0; i < slots.length; i++) {
                            int x = i % width - left;
                            int y = i / width - top;
                            char symbol = x < 0 || y < 0 || x >= columns || y >= rows.length
                                    ? '.' : rows[y].charAt(mirror == 0 ? x : columns - x - 1);
                            String expected = symbol == '.' ? null : inputs.get(symbol - 'A');
                            if (!java.util.Objects.equals(expected, slots[i])
                                    && !("COPPER_INGOT".equals(expected) && "legacy_ingot_copper".equals(slots[i]))
                                    && !("WOOL".equals(expected) && slots[i] != null && slots[i].endsWith("_WOOL"))) {
                                correct = false;
                                break;
                            }
                        }
                        if (correct) return true;
                    }
                }
            }
            return false;
        }
    }

    private static final String STEEL = "legacy_compressed_steel", TIN = "legacy_compressed_tin",
            AL = "legacy_compressed_aluminum", BRONZE = "legacy_compressed_bronze",
            IRON = "legacy_compressed_iron", COPPER = "legacy_compressed_copper",
            PLATE = "legacy_heavy_plating_tier1", BASIC = "legacy_wafer_basic",
            ADVANCED = "legacy_wafer_advanced", WIRE = "aluminum_wire", CAN = "legacy_tin_canister",
            FAN = "legacy_oxygen_fan", VENT = "legacy_oxygen_vent", CONCENTRATOR = "legacy_oxygen_concentrator",
            METEOR = "legacy_ingot_meteoric_iron", METEOR_PLATE = "legacy_compressed_meteoric_iron",
            ALUMINUM = "legacy_ingot_aluminum", ENGINE = "legacy_rocket_engine_tier1";
    private final List<Plan> table = new ArrayList<>();

    private void add(String output, int count, String shape, String... ids) {
        table.add(new Plan(output, count, shape, List.of(ids)));
    }

    static final List<Plan> COMPRESSOR = List.of(
            pair(COPPER, "COPPER_INGOT"), pair(TIN, "legacy_ingot_tin"), pair(AL, ALUMINUM),
            pair(IRON, "IRON_INGOT"), new Plan(BRONZE, 1, "", List.of(COPPER, TIN)),
            new Plan(STEEL, 1, "", List.of("COAL", IRON, "COAL")),
            new Plan(METEOR_PLATE, 1, "", List.of(METEOR)),
            new Plan("legacy_reinforced_plate_t2", 1, "", List.of(PLATE, METEOR_PLATE)),
            new Plan(PLATE, 2, "ABC/ABC", List.of(STEEL, AL, BRONZE)));

    private static Plan pair(String result, String input) {
        return new Plan(result, 1, "", List.of(input, input));
    }

    static final List<Plan> CIRCUITS = List.of(
            circuit("legacy_wafer_solar", 9, "LAPIS_LAZULI"),
            circuit(BASIC, 3, "REDSTONE_TORCH"), circuit(ADVANCED, 1, "REPEATER"));

    private static Plan circuit(String output, int amount, String catalyst) {
        return new Plan(output, amount, "", List.of("DIAMOND", "legacy_raw_silicon", "legacy_raw_silicon", "REDSTONE", catalyst));
    }

    static Plan machine(boolean circuit, String[] slots) {
        if (slots.length != (circuit ? 5 : 9)) return null;
        for (Plan plan : circuit ? CIRCUITS : COMPRESSOR) {
            if (circuit ? plan.inputs().equals(Arrays.asList(slots)) : plan.matches(slots)) return plan;
        }
        return null;
    }

    static final List<Plan> FURNACE = List.of(
            smelt("legacy_meteor_throwable_hot", 1, "legacy_meteor_throwable"),
            smelt(METEOR, 1, "core_meteoric_iron_raw"),
            smelt("legacy_ingot_copper", 1, "moon_copper_ore"),
            smelt("legacy_ingot_tin", 1, "moon_tin_ore"),
            smelt("core_cheese_curd", 1, "moon_cheese_ore"),
            smelt("legacy_ingot_tin", 3, CAN),
            smelt("legacy_ingot_copper", 3, "legacy_copper_canister"));

    private static Plan smelt(String output, int count, String input) {
        return new Plan(output, count, "", List.of(input));
    }

    static final List<String> COLORS = List.of("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");
    static final List<Plan> TABLE = List.copyOf(new EarthRecipeBook().table);

    static Plan lookup(String[] slots) {
        if (slots.length != 4 && slots.length != 9) return null;
        for (Plan plan : TABLE) if (plan.matches(slots)) return plan;
        return null;
    }

    private EarthRecipeBook() {
        add(WIRE, 6, "AAA/BBB/AAA", "WOOL", ALUMINUM);
        add("heavy_aluminum_wire", 1, "A/B/C", "WOOL", WIRE, ALUMINUM);
        add("heavy_aluminum_wire", 1, "C/B/A", "WOOL", WIRE, ALUMINUM);
        add("coal_generator", 1, "AAA/BCB/BDB", "COPPER_INGOT", "IRON_INGOT", "FURNACE", WIRE);
        add("energy_storage_module", 1, "AAA/BBB/AAA", STEEL, "legacy_battery_empty");
        add("electric_furnace", 1, "AAA/ABA/CDC", STEEL, "FURNACE", AL, BASIC);
        add("energy_storage_cluster", 1, "ABA/BCB/ABA", "energy_storage_module", STEEL, ADVANCED);
        add("electric_arc_furnace", 1, "AAA/ABA/CDC", PLATE, "electric_furnace", METEOR, ADVANCED);
        add("ingot_compressor", 1, "ABA/ACA/ADA", ALUMINUM, "ANVIL", "COPPER_INGOT", BASIC);
        add("electric_compressor", 1, "ABA/ACA/DED", STEEL, "ANVIL", BRONZE, WIRE, ADVANCED);
        add("circuit_fabricator", 1, "ABA/CDC/EFE", ALUMINUM, "LEVER", "STONE_BUTTON", "FURNACE", WIRE, "REDSTONE_TORCH");
        add("oxygen_storage_module", 1, "AAA/BBB/AAA", STEEL, "legacy_oxygen_tank_heavy_empty");
        add("legacy_battery_empty", 1, ".A./ABA/ACA", TIN, "REDSTONE", "COAL");
        add(ENGINE, 1, ".AB/CDC/CEC", "FLINT_AND_STEEL", "STONE_BUTTON", PLATE, CAN, VENT);
        add("legacy_rocket_booster_tier1", 1, "ABA/ACA/DED", METEOR_PLATE, "YELLOW_WOOL", "legacy_fuel_canister_full", PLATE, VENT);
        add("legacy_rocket_nose_cone", 1, ".A./.B./B.B", "REDSTONE_TORCH", PLATE);
        add("legacy_rocket_fins", 1, ".A./BAB/B.B", STEEL, PLATE);
        add("flight_assembly_bench", 1, "ABA/CDC/AEA", STEEL, "CRAFTING_TABLE", "LEVER", ADVANCED, "REDSTONE_TORCH");
        add("flight_platform_parts", 9, "AAA/BBB", IRON, "IRON_BLOCK");
        add("buggy_fueling_pad", 9, "AAA/BBB", STEEL, "IRON_BLOCK");
        add("legacy_buggy_material_wheel", 1, ".A./ABA/.A.", "LEATHER", STEEL);
        add("legacy_buggy_material_seat", 1, "..A/.BA/AAA", STEEL, IRON);
        add("legacy_buggy_material_storage", 1, "AAA/BCB/AAA", STEEL, IRON, "CHEST");
        add("legacy_sensor_lens", 1, "ABA/BCB/ABA", "REDSTONE", "GLASS_PANE", METEOR_PLATE);
        add("core_sensor_glasses", 1, "ABA/A.A/CDC", "STRING", "DIAMOND", "legacy_sensor_lens", METEOR);
        add(CAN, 2, "A.A/A.A/AAA", "legacy_ingot_tin");
        add("legacy_copper_canister", 2, "A.A/A.A/AAA", "COPPER_INGOT");
        add("legacy_liquid_canister_empty", 1, "ABA/ACA/ADA", TIN, STEEL, "GLASS", CAN);
        add("liquid_processor", 1, ".A./BAB/CDC", "legacy_copper_canister", "STONE", STEEL, "FURNACE");
        add("propellant_transfer", 1, "AAA/ABA/CDC", STEEL, CAN, AL, BASIC);
        add("air_duct", 6, "AAA/.../AAA", "GLASS_PANE");
        add("legacy_oxygen_tank_light_empty", 1, "A/B/C", "LIME_WOOL", CAN, COPPER);
        add("legacy_oxygen_tank_medium_empty", 1, "AA/BB/CC", "ORANGE_WOOL", CAN, TIN);
        add("legacy_oxygen_tank_heavy_empty", 1, "AAA/BBB/CCC", "RED_WOOL", CAN, STEEL);
        add("legacy_oxygen_mask", 1, "AAA/ABA/AAA", "GLASS_PANE", "IRON_HELMET");
        add("legacy_oxygen_gear", 1, ".A./ABA/A.A", "air_duct", CONCENTRATOR);
        add("air_sensor", 1, "AAA/BCB/DED", STEEL, VENT, BASIC, "REDSTONE", AL);
        add("air_distributor", 1, "ABA/CDC/ABA", STEEL, FAN, VENT, AL);
        add("air_regulator", 1, "ABA/CDC/ABA", AL, STEEL, VENT, FAN);
        add("air_harvester", 1, "AAA/BCD/EFE", STEEL, FAN, CAN, VENT, AL, CONCENTRATOR);
        add(FAN, 1, "A.A/.B./ACA", STEEL, BASIC, "REDSTONE");
        add(CONCENTRATOR, 1, "ABA/BCB/ADA", STEEL, TIN, CAN, VENT);
        add(VENT, 1, "", TIN, TIN, TIN, STEEL);
        add("oxygen_compressor", 1, "ABA/BCB/ADA", STEEL, AL, CONCENTRATOR, BRONZE);
        add("oxygen_decompressor", 1, "ABA/CDC/AEA", STEEL, FAN, AL, CONCENTRATOR, "REDSTONE_TORCH");
        add("pressure_hatch_frame", 4, "AAA/BCB/AAA", AL, STEEL, CONCENTRATOR);
        add("pressure_hatch_controller", 1, "AAA/BCB/AAA", STEEL, METEOR_PLATE, BASIC);
        add("legacy_ambient_thermal_controller", 1, "ABA/CDC/CEC", "REDSTONE", VENT, BRONZE, STEEL, BASIC);
        add("legacy_solar_module_single", 2, "AAA/BBB/CCC", "GLASS", "legacy_wafer_solar", WIRE);
        add("legacy_solar_module_full", 1, "AAA/BBB/AAA", "legacy_solar_module_single", WIRE);
        add("basic_solar_panel", 1, "ABA/ACA/DED", STEEL, "legacy_solar_module_full", "legacy_steel_pole", WIRE, BASIC);
        add("advanced_solar_panel", 1, "ABA/ACA/DED", STEEL, "legacy_solar_module_full", "legacy_steel_pole", "heavy_aluminum_wire", ADVANCED);
        add("cargo_loader", 1, "ABA/CDC/AAA", STEEL, "HOPPER", AL, "CHEST");
        add("cargo_unloader", 1, "AAA/CDC/ABA", STEEL, "HOPPER", AL, "CHEST");
        add("oxygen_independent_torch", 4, "A/B", "GLOWSTONE_DUST", "STICK");
        add("legacy_frequency_module", 1, ".A./BCB/DED", AL, IRON, "REPEATER", "REDSTONE", BASIC);
        add("legacy_standard_wrench", 1, "..A/.B./B..", STEEL, BRONZE);
        add("JACK_O_LANTERN", 1, "A/B", "CARVED_PUMPKIN", "pressure_torch_cold");
        add("area_luminaire", 1, "ABA/BCB/ABA", "legacy_ingot_desh", "GLOWSTONE_DUST", "legacy_battery_full");
        add("attitude_thruster", 1, "ABC/DED", "legacy_fuel_canister_full", ADVANCED, ENGINE, STEEL, METEOR);
        add("status_terminal", 1, "ABA/BCB/ABA", STEEL, BASIC, "GLASS");
        add("telemetry_node", 1, "ABA/ACA/DDD", TIN, "legacy_frequency_module", BASIC, COPPER);
        add("legacy_canvas", 1, ".AB/AAA/BA.", "STRING", "STICK");
        add("legacy_parachute_white", 1, "AAA/B.B/.B.", "legacy_canvas", "STRING");
        add("legacy_steel_pole", 2, "A/A/A", STEEL);
        // The original unqualified flag stack is metadata 0. The white variant is 16.
        add("legacy_flag_american", 1, "ABB/ABB/A..", "legacy_steel_pole", "legacy_canvas");
        for (String color : COLORS) {
            String variant = switch (color) {
                case "magenta" -> "pink_meta_9";
                case "pink" -> "pink_meta_11";
                default -> color;
            };
            add("legacy_parachute_" + variant, 1, "", "legacy_parachute_white", color.toUpperCase(java.util.Locale.ROOT) + "_DYE");
        }
        // In 1.7.10 these materials were dye metadata 0, 3, 4 and 15 respectively.
        add("legacy_parachute_black", 1, "", "legacy_parachute_white", "INK_SAC");
        add("legacy_parachute_brown", 1, "", "legacy_parachute_white", "COCOA_BEANS");
        add("legacy_parachute_blue", 1, "", "legacy_parachute_white", "LAPIS_LAZULI");
        add("legacy_parachute_white", 1, "", "legacy_parachute_white", "BONE_MEAL");
        add("legacy_heavy_duty_pickaxe", 1, "AAA/.B./.B.", STEEL, "STICK");
        add("legacy_heavy_duty_axe", 1, "AA/AB/.B", STEEL, "STICK");
        add("legacy_heavy_duty_hoe", 1, "AA/.B/.B", STEEL, "STICK");
        add("legacy_heavy_duty_shovel", 1, "A/B/B", STEEL, "STICK");
        add("legacy_heavy_duty_sword", 1, "A/A/B", STEEL, "STICK");
        add("legacy_heavy_duty_boots", 1, "A.A/A.A", STEEL);
        add("legacy_heavy_duty_chestplate", 1, "A.A/AAA/AAA", STEEL);
        add("legacy_heavy_duty_leggings", 1, "AAA/A.A/A.A", STEEL);
        add("legacy_heavy_duty_helmet", 1, "AAA/A.A", STEEL);
        add("tin_decoration_1", 4, "AB", "STONE", TIN);
        add("tin_decoration_2", 4, "A/B", "STONE", TIN);
        add("sealed_oxygen_pipe", 1, "ABA", "tin_decoration_2", "air_duct");
        add("sealed_aluminum_wire", 1, "ABA", "tin_decoration_2", WIRE);
        add("sealed_heavy_aluminum_wire", 1, "ABA", "tin_decoration_2", "heavy_aluminum_wire");
        building("tin_decoration_2", "tin_panel", "tin_panel_stairs");
        building("tin_decoration_1", "tin_trim", "tin_trim_stairs");
        building("moon_stone", "moon_stone", "lunar_stone_stairs");
        building("moon_dungeon_bricks", "moon_brick", "lunar_brick_stairs");
        storage("copper_storage_block", "legacy_ingot_copper");
        storage("tin_storage_block", "legacy_ingot_tin");
        storage("aluminum_storage_block", ALUMINUM);
        storage("meteor_iron_block", METEOR);
        add("ration_block", 1, "AAA/ABA/AAA", "core_cheese_curd", "MILK_BUCKET");
        for (String food : List.of("APPLE", "CARROT", "MELON_SLICE", "POTATO")) {
            String name = food.equals("MELON_SLICE") ? "melon" : food.toLowerCase(java.util.Locale.ROOT);
            add("legacy_dehydrated_" + name, 1, "", CAN, food, food);
        }
        add("legacy_meteor_throwable", 3, "", "core_meteoric_iron_raw");
        planetComponents();
    }

    // Planets also registered these workbench recipes before players could leave Earth.
    private void planetComponents() {
        add("mars_carbon_fragments", 8, "", "COAL");
        add("mars_carbon_fragments", 4, "", "CHARCOAL");
        add("volatile_gas_duct", 6, "AAA/.../AAA", "COPPER_INGOT");
        add("legacy_slimeling_cargo", 1, "ABA/ACA/.D.", "LEATHER", "DIAMOND", "SLIME_BALL", "CHEST");
        add("legacy_fluid_manip", 1, "ABA/CDC/ABA", METEOR, FAN, "SLIME_BALL", ADVANCED);
        String tank = "legacy_oxygen_tank_heavy_empty", control = "legacy_fluid_manip";
        add("asteroids_atmospheric_valve", 1, "ABA/.A.", "legacy_ingot_desh", VENT);
        add("gas_liquefier", 1, "ABC/DEC/FGH", tank, VENT, "legacy_oxygen_tank_medium_empty",
                "air_duct", control, "oxygen_decompressor", BRONZE, "oxygen_compressor");
        add("methane_synthesizer", 1, "ABA/CDC/EFG", tank, VENT, "air_duct", control,
                "electric_furnace", BRONZE, "oxygen_compressor");
        add("water_electrolyzer", 1, "ABA/CDC/EFE", tank, VENT, "air_duct", control, COPPER, BRONZE);
        add("cryogenic_chamber", 1, "ABA/ACA/ABA", "legacy_compressed_desh", "legacy_reinforced_plate_t2", "WHITE_BED");
        add("asteroids_grapple", 1, "..A/BA./BB.", "STRING", "IRON_INGOT");
        add("legacy_beam_core", 1, "ABA/BCB/ABA", "REDSTONE", IRON, "GLASS_PANE");
        add("legacy_thermal_cloth", 1, ".A./ABA/.A.", "WOOL", "REDSTONE");
        add("legacy_thermal_helm", 1, "AAA/A.A", "legacy_thermal_cloth");
        add("legacy_thermal_chestplate", 1, "A.A/AAA/AAA", "legacy_thermal_cloth");
        add("legacy_thermal_leggings", 1, "AAA/A.A/A.A", "legacy_thermal_cloth");
        add("legacy_thermal_boots", 1, "A.A/A.A", "legacy_thermal_cloth");
        add("GREEN_DYE", 2, "", "YELLOW_DYE", "LAPIS_LAZULI");
        add("SLIME_BALL", 1, "ABA/BCB/ABA", "GREEN_DYE", "SUGAR", "core_cheese_curd");
    }

    private void building(String block, String base, String stairs) {
        add(stairs, 4, "A../AA./AAA", block);
        add(base + "_slab", 6, "AAA", block);
        add(base + "_wall", 6, "AAA/AAA", block);
    }

    private void storage(String block, String ingot) {
        add(block, 1, "AAA/AAA/AAA", ingot);
        add(ingot, 9, "A", block);
    }
}
