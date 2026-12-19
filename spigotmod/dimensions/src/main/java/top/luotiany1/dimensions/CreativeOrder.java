package top.luotiany1.dimensions;

import java.util.List;

/** Inventory subtypes in the order exposed by the Core and Planets creative tabs. */
final class CreativeOrder {
    static final List<String> BLOCKS = List.of("""
        unrefined_feedstock liquid_propellant flight_platform_parts buggy_fueling_pad air_harvester oxygen_compressor oxygen_decompressor air_distributor air_regulator
        air_sensor air_duct liquid_processor propellant_transfer cargo_loader cargo_unloader flight_assembly_bench tin_decoration_1 tin_decoration_2
        earth_copper_ore earth_tin_ore earth_aluminum_ore earth_silicon_ore copper_storage_block tin_storage_block aluminum_storage_block meteor_iron_block pressure_hatch_frame
        pressure_hatch_controller sealed_oxygen_pipe sealed_aluminum_wire sealed_heavy_aluminum_wire descent_supply_case basic_solar_panel advanced_solar_panel radio_array coal_generator
        ingot_compressor electric_compressor circuit_fabricator oxygen_storage_module energy_storage_module electric_furnace energy_storage_cluster electric_arc_furnace aluminum_wire
        heavy_aluminum_wire oxygen_independent_torch impact_fragment moon_copper_ore moon_tin_ore moon_cheese_ore moon_dirt moon_stone moon_grass
        moon_dungeon_bricks ration_block attitude_thruster status_terminal telemetry_node area_luminaire expedition_cache_basic tin_panel_stairs tin_trim_stairs
        lunar_stone_stairs lunar_brick_stairs tin_panel_wall tin_trim_wall moon_stone_wall moon_brick_wall mars_cobble_wall mars_brick_wall tin_panel_slab
        tin_trim_slab moon_stone_slab moon_brick_slab mars_cobble_slab mars_brick_slab expedition_cache_mid expedition_cache_high asteroid_rock_0 asteroid_rock_1
        asteroid_rock_2 asteroid_aluminum_ore asteroid_ilmenite_ore asteroid_iron_ore field_walkway walkway_power_bus walkway_air_duct beam_relay beam_intake
        """.strip().split("\\s+"));
    static final List<String> ITEMS = List.of("""
        core_bucket_oil core_bucket_fuel legacy_rocket_tier1 legacy_rocket_tier1_18cargo legacy_rocket_tier1_36cargo legacy_rocket_tier1_54cargo legacy_rocket_tier1_prefueled legacy_oxygen_mask legacy_oxygen_gear
        legacy_oxygen_tank_light_full legacy_oxygen_tank_light_empty legacy_oxygen_tank_medium_full legacy_oxygen_tank_medium_empty legacy_oxygen_tank_heavy_full legacy_oxygen_tank_heavy_empty legacy_sensor_lens core_sensor_glasses legacy_heavy_duty_pickaxe
        legacy_heavy_duty_axe legacy_heavy_duty_hoe legacy_heavy_duty_shovel legacy_heavy_duty_sword legacy_heavy_duty_helmet legacy_heavy_duty_chestplate legacy_heavy_duty_leggings legacy_heavy_duty_boots legacy_tin_canister
        legacy_copper_canister legacy_oxygen_vent legacy_oxygen_fan legacy_oxygen_concentrator legacy_rocket_engine_tier1 legacy_rocket_booster_tier1 legacy_heavy_plating_tier1 legacy_rocket_nose_cone legacy_rocket_fins
        legacy_steel_pole legacy_canvas legacy_oil_canister_full legacy_liquid_canister_empty legacy_fuel_canister_full legacy_schematic_moon_buggy legacy_schematic_rocket_tier2 legacy_tier1_key legacy_buggy_material_wheel
        """.strip().split("\\s+"));
}
