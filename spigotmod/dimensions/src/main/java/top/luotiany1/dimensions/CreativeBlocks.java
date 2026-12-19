package top.luotiany1.dimensions;

import java.util.List;

/** Public Core and Planets inventory variants in creative order, without optional mod integrations. */
final class CreativeBlocks {
    private CreativeBlocks() {}

    static final List<String> IDS = List.of("""
        unrefined_feedstock liquid_propellant flight_platform_parts buggy_fueling_pad air_harvester oxygen_compressor oxygen_decompressor air_distributor air_regulator
        air_sensor air_duct liquid_processor propellant_transfer cargo_loader cargo_unloader flight_assembly_bench tin_decoration_1 tin_decoration_2
        earth_copper_ore earth_tin_ore earth_aluminum_ore earth_silicon_ore copper_storage_block tin_storage_block aluminum_storage_block meteor_iron_block pressure_hatch_frame
        pressure_hatch_controller sealed_aluminum_wire sealed_heavy_aluminum_wire sealed_oxygen_pipe descent_supply_case basic_solar_panel advanced_solar_panel radio_array coal_generator
        ingot_compressor electric_compressor circuit_fabricator oxygen_storage_module energy_storage_module electric_furnace energy_storage_cluster electric_arc_furnace aluminum_wire
        heavy_aluminum_wire oxygen_independent_torch impact_fragment moon_copper_ore moon_tin_ore moon_cheese_ore moon_dirt moon_stone moon_grass
        moon_dungeon_bricks ration_block attitude_thruster status_terminal telemetry_node area_luminaire expedition_cache_basic tin_panel_stairs tin_trim_stairs
        lunar_stone_stairs lunar_brick_stairs tin_panel_wall tin_trim_wall moon_stone_wall moon_brick_wall mars_cobble_wall mars_brick_wall tin_panel_slab
        tin_trim_slab moon_stone_slab moon_brick_slab mars_cobble_slab mars_brick_slab expedition_cache_mid expedition_cache_high asteroid_rock_0 asteroid_rock_1
        asteroid_rock_2 asteroid_aluminum_ore asteroid_ilmenite_ore asteroid_iron_ore field_walkway walkway_power_bus walkway_air_duct beam_relay beam_intake
        relay_platform dense_ice extractor_berth bio_suspension mars_copper_ore mars_tin_ore mars_desh_ore mars_iron_ore mars_cobblestone
        mars_surface mars_subsoil mars_dungeon_bricks desh_block mars_stone cave_tendrils slimeling_egg_red slimeling_egg_blue slimeling_egg_yellow
        volatile_egg terraformer cryogenic_chamber launch_controller gas_liquefier methane_synthesizer water_electrolyzer red_rubble_stairs red_brick_stairs
        volatile_gas_duct
        """.strip().split("\\s+"));
}
