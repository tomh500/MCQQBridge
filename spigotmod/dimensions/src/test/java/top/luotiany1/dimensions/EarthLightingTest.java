package top.luotiany1.dimensions;

import org.bukkit.Material;

public final class EarthLightingTest {
    public static void main(String[] args) {
        int sensor = 0, torch = 0;
        for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
            if (EarthLighting.sample(true, x, y, z)) sensor++;
            if (EarthLighting.sample(false, x, y, z)) torch++;
        }
        if (sensor != 26 || torch != 6) throw new AssertionError("oxygen neighbourhood");
        for (String id : new String[] {"pressure_torch_cold", "pressure_torch_warm",
                "oxygen_independent_torch", "air_sensor"}) {
            if (!EarthLighting.matches(id, Material.SMOOTH_STONE)) throw new AssertionError("old save " + id);
        }
        if (EarthLighting.matches("air_sensor", Material.REDSTONE_TORCH)
                || EarthLighting.matches("pressure_torch_cold", Material.REDSTONE_BLOCK)
                || EarthLighting.matches("oxygen_independent_torch", Material.TORCH)
                || EarthLighting.matches("oxygen_compressor", Material.REDSTONE_BLOCK)
                || EarthLighting.matches(null, Material.TORCH))
            throw new AssertionError("unrelated carriers");
        if (!EarthLighting.matches("air_sensor", Material.REDSTONE_BLOCK)
                || !EarthLighting.matches("oxygen_independent_torch", Material.SOUL_WALL_TORCH)
                || !EarthLighting.matches("pressure_torch_warm", Material.WALL_TORCH)
                || !EarthLighting.matches("pressure_torch_cold", Material.REDSTONE_WALL_TORCH))
            throw new AssertionError("alternate carriers");
        if (EarthLighting.dropped(Material.SOUL_WALL_TORCH) != Material.SOUL_TORCH
                || EarthLighting.dropped(Material.WALL_TORCH) != Material.TORCH
                || EarthLighting.dropped(Material.REDSTONE_WALL_TORCH) != Material.REDSTONE_TORCH
                || EarthLighting.dropped(Material.DIAMOND_ORE) != Material.DIAMOND_ORE)
            throw new AssertionError("drops");
        System.out.println("EarthLightingTest OK");
    }
}
