package top.luotiany1.dimensions;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import org.bukkit.Material;
import static top.luotiany1.dimensions.LunarBlockCatalog.Module;

/** Exercises the complete block identity catalog without starting Bukkit. */
public final class FoundationRegistryTest {
    public static void main(String[] args) {
        var ids = new HashSet<String>();
        var sources = new HashSet<LunarBlockCatalog.Source>();
        var totals = new EnumMap<Module, Integer>(Module.class);
        for (var block : LunarBlockCatalog.entries()) {
            if (!ids.add(block.id()) || !sources.add(block.source())
                    || LunarBlockCatalog.find(block.id()).orElseThrow() != block) {
                throw new AssertionError("Duplicate or inaccessible block identity " + block.id());
            }
            totals.merge(block.source().module(), 1, Integer::sum);
            Material expected = block.decorativePlacement() ? block.carrier() : Material.SMOOTH_STONE;
            if (block.placedCarrier() != expected) throw new AssertionError("Unexpected block carrier " + block.id());
        }
        if (!totals.equals(Map.of(Module.CORE, 50, Module.MARS, 10, Module.ASTEROIDS, 13))) {
            throw new AssertionError("Unexpected block totals " + totals);
        }
        if (LunarBlockCatalog.find(RocketPlatform.PAD_ID).orElseThrow().placedCarrier() != Material.POLISHED_DEEPSLATE
                || LunarBlockCatalog.find("pressurized_air").orElseThrow().placedCarrier() != Material.SMOOTH_STONE
                || LunarBlockCatalog.find("liquid_propellant").orElseThrow().placedCarrier() != Material.SMOOTH_STONE) {
            throw new AssertionError("Active platform or inert carrier contract changed");
        }
        System.out.println("PASS 73 unique block IDs, source crosswalk and placement carriers " + totals);
    }
}
