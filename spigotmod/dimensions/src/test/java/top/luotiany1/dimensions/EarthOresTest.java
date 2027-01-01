package top.luotiany1.dimensions;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.bukkit.Material;
import top.luotiany1.dimensions.EarthOres.Ore;

public final class EarthOresTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    private static Set<Integer> positions(long seed, int chunk, Set<Ore> enabled) {
        Set<Integer> result = new HashSet<>();
        EarthOres.visit(seed, chunk, -chunk, enabled, (x, y, z, ore) -> {
            check(enabled.contains(ore));
            check(x >= 0 && x < 16 && z >= 0 && z < 16 && y >= 0 && y < ore.height);
            result.add(ore.ordinal() << 16 | y << 8 | x << 4 | z);
        });
        return result;
    }

    public static void main(String[] args) {
        check(Ore.find("earth_copper_ore") == null);
        check(LunarBlockCatalog.find("earth_copper_ore").isEmpty());
        check(!CreativeOrder.BLOCKS.contains("earth_copper_ore"));
        check(EarthWear.detectable("copper_ore"));
        int[] attempts = {22, 18, 3};
        int[] heights = {60, 45, 25};
        var all = EnumSet.allOf(Ore.class);
        check(positions(0, 0, Set.of()).isEmpty());
        // 1.7.10 float endpoints at world (1000000, -1000000) exclude local (11, 21, 10).
        check(positions(6, 62500, Set.of(Ore.SILICON)).equals(Set.of(
                135830, 135831, 135847, 136086, 136619, 136635,
                136874, 136890, 136956, 136957, 137196, 137197)));
        for (int chunk = -32; chunk <= 32; chunk++) {
            var combined = positions(1234, chunk, all);
            check(combined.equals(positions(1234, chunk, all)));
            check(!combined.equals(positions(1235, chunk, all)));
            for (Ore ore : all) {
                var single = positions(1234, chunk, Set.of(ore));
                check(combined.containsAll(single));
                combined.removeAll(single);
            }
            check(combined.isEmpty());
        }
        Random random = new Random(23);
        int[] fortune = new int[5];
        for (Ore ore : all) {
            check(ore.attempts == attempts[ore.ordinal()] && ore.height == heights[ore.ordinal()]);
            check(Ore.find(ore.id) == ore);
            check(ore.harvestable(Material.IRON_PICKAXE) && ore.harvestable(Material.NETHERITE_PICKAXE));
            check(ore.harvestable(Material.STONE_PICKAXE) == (ore == Ore.SILICON));
            check(ore.harvestable(Material.COPPER_PICKAXE) == (ore == Ore.SILICON));
            check(!ore.harvestable(Material.GOLDEN_PICKAXE) && !ore.harvestable(Material.IRON_AXE));
            check(ore.harvest(false, 0, random).equals(
                    new EarthOres.Drop(ore == Ore.SILICON ? "legacy_raw_silicon" : ore.id, 1)));
            check(ore.harvest(true, 3, random).equals(new EarthOres.Drop(ore.id, 1)));
            for (int count = 0; count < 10000; count++) {
                var drop = ore.harvest(false, 3, random);
                if (ore == Ore.SILICON) {
                    check(drop.id().equals("legacy_raw_silicon"));
                    fortune[drop.count()]++;
                } else check(drop.equals(new EarthOres.Drop(ore.id, 1)));
            }
        }
        check(fortune[0] == 0 && Math.abs(fortune[1] - 4000) < 200);
        for (int i = 2; i <= 4; i++) check(Math.abs(fortune[i] - 2000) < 200);
        System.out.println("Earth ore bounds, switches, deterministic generation and harvest passed");
    }
}
