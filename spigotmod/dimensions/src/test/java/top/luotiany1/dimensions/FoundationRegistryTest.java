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
            var source = block.source();
            if (LunarBlockCatalog.findSource(source.module(), source.symbol(), source.metadata()).orElseThrow() != block) {
                throw new AssertionError("Broken metadata lookup " + block.id());
            }
            Material expected = switch (block.id()) {
                case "oxygen_independent_torch" -> Material.SOUL_TORCH;
                case "pressure_torch_cold", "pressure_torch_warm" -> Material.TORCH;
                default -> block.decorativePlacement() ? block.carrier() : Material.SMOOTH_STONE;
            };
            if (block.placedCarrier() != expected) throw new AssertionError("Unexpected block carrier " + block.id());
        }
        if (!totals.equals(Map.of(Module.CORE, 130, Module.MARS, 29, Module.ASTEROIDS, 19))) {
            throw new AssertionError("Unexpected block totals " + totals);
        }
        if (LunarBlockCatalog.find(RocketPlatform.PAD_ID).orElseThrow().placedCarrier() != Material.POLISHED_DEEPSLATE
                || LunarBlockCatalog.find("pressurized_air").orElseThrow().placedCarrier() != Material.SMOOTH_STONE
                || LunarBlockCatalog.find("liquid_propellant").orElseThrow().placedCarrier() != Material.SMOOTH_STONE) {
            throw new AssertionError("Active platform or inert carrier contract changed");
        }
        if (!LunarBlockCatalog.findSource(Module.CORE, "blockMoon", 14).orElseThrow().id().equals("moon_dungeon_bricks")
                || LunarBlockCatalog.findSource(Module.CORE, "blockMoon", 6).isPresent()
                || !LunarBlockCatalog.findSource(Module.CORE, "landingPad", 0).orElseThrow().id().equals(RocketPlatform.PAD_ID)
                || !LunarBlockCatalog.findSource(Module.MARS, "machineT2", 8).orElseThrow().id().equals("water_electrolyzer")) {
            throw new AssertionError("Incorrect legacy subtype mapping");
        }
        System.out.println("PASS " + ids.size() + " unique block IDs, source crosswalk and placement carriers " + totals);
    }
}
