package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import top.luotiany1.dimensions.EarthRecipeBook.Plan;

final class EarthCatalogRecipes {
    private final String prefix;
    private final Function<String, Map<String, Object>> describe;
    private final Map<String, Map<String, Object>> cache = new HashMap<>();
    private final List<Map<String, Object>> recipes = new ArrayList<>();

    private EarthCatalogRecipes(String namespace, Function<String, Map<String, Object>> describe) {
        this.prefix = namespace + ":";
        this.describe = describe;
    }

    static List<Map<String, Object>> build(DimensionPlugin plugin, Function<ItemStack, Map<String, Object>> describe) {
        return encode(new NamespacedKey(plugin, "earth").getNamespace(), id -> describe.apply(
                Character.isUpperCase(id.charAt(0)) ? new ItemStack(Material.valueOf(id)) : plugin.earthItem(id, 1)));
    }

    static List<Map<String, Object>> encode(String namespace, Function<String, Map<String, Object>> describe) {
        var catalog = new EarthCatalogRecipes(namespace, describe);
        catalog.collect();
        return List.copyOf(catalog.recipes);
    }

    private void collect() {
        var variants = new HashMap<String, Integer>();
        for (var plan : EarthRecipeBook.TABLE) {
            String name = plan.output().toLowerCase(Locale.ROOT);
            int variant = variants.merge(name, 1, Integer::sum);
            boolean shapeless = plan.shape().isEmpty();
            add("earth/" + name + (variant == 1 ? "" : "_" + variant),
                    shapeless ? "工作台 · 无序" : "工作台 · 有序",
                    shapeless ? "crafting_shapeless" : "crafting_shaped", 0, plan);
        }
        for (var plan : EarthRecipeBook.FURNACE) {
            add("earth/smelt_" + plan.inputs().getFirst(), "熔炉", "smelting", 200, plan);
        }
        for (var ore : EarthOres.Ore.values()) {
            if (ore != EarthOres.Ore.SILICON) add("smelt_" + ore.id, "熔炉", "smelting", 200,
                    new Plan("legacy_ingot_" + ore.metal, 1, "", List.of(ore.id)));
        }
        for (var plan : EarthRecipeBook.COMPRESSOR) {
            add("earth/compress/" + plan.output(), "压缩机", "compressor", EarthMachines.Machine.PRESS.ticks, plan);
        }
        for (var plan : EarthRecipeBook.CIRCUITS) {
            add("earth/circuit/" + plan.output(), "电路板制造机", "circuit_fabricator",
                    EarthMachines.Machine.CIRCUIT.ticks, plan);
        }
        for (int chests = 0; chests <= 3; chests++) {
            String suffix = chests == 0 ? "" : "_" + (18 * chests) + "cargo";
            for (int tier = 1; tier <= 2; tier++) {
                var parts = new java.util.LinkedHashMap<String, Integer>();
                parts.put("legacy_rocket_nose_cone", 1);
                if (tier == 1) parts.put("legacy_heavy_plating_tier1", 8);
                else {
                    parts.put("legacy_reinforced_plate_t2", 10);
                    parts.put("legacy_rocket_booster_tier1", 2);
                }
                parts.put("legacy_rocket_fins", 4);
                parts.put("legacy_rocket_engine_tier1", 1);
                parts.put("CHEST", chests);
                assembly("legacy_rocket_tier" + tier + suffix, parts);
            }
            assembly(EarthBuggy.BASE + suffix, new java.util.TreeMap<>(EarthBuggy.requirements(chests)));
        }
    }

    // NASA benches exceed nine slots. Group equal parts and show the required stack counts.
    private void assembly(String output, Map<String, Integer> parts) {
        var slots = parts.entrySet().stream().filter(e -> e.getValue() > 0)
                .map(e -> List.of(stack(e.getKey(), e.getValue()))).toList();
        emit("earth/nasa/" + output, "NASA · 材料清单", "nasa_workbench", 0, slots, stack(output, 1));
    }

    private void add(String path, String label, String type, int ticks, Plan plan) {
        var slots = new ArrayList<List<Map<String, Object>>>();
        if (plan.shape().isEmpty()) {
            for (String id : plan.inputs()) slots.add(choices(id));
        } else {
            var rows = plan.shape().split("/");
            for (int i = 0; i < 9; i++) {
                String row = i / 3 < rows.length ? rows[i / 3] : "";
                char symbol = i % 3 < row.length() ? row.charAt(i % 3) : '.';
                slots.add(symbol == '.' ? List.of() : choices(plan.inputs().get(symbol - 'A')));
            }
        }
        emit(path, label, type, ticks, List.copyOf(slots), stack(plan.output(), plan.amount()));
    }

    private void emit(String path, String label, String type, int ticks, List<List<Map<String, Object>>> slots,
                      Map<String, Object> output) {
        if (slots.size() > 9) throw new IllegalArgumentException("Oversized recipe " + path);
        recipes.add(Map.of("id", prefix + path, "label", label, "type", type,
                "ticks", ticks, "inputs", slots, "output", output));
    }

    private List<Map<String, Object>> choices(String id) {
        if ("COPPER_INGOT".equals(id)) return List.of(stack(id, 1), stack("legacy_ingot_copper", 1));
        if (!"WOOL".equals(id)) return List.of(stack(id, 1));
        return EarthRecipeBook.COLORS.stream().map(c -> stack(c.toUpperCase(Locale.ROOT) + "_WOOL", 1)).toList();
    }

    private Map<String, Object> stack(String id, int amount) {
        var template = cache.computeIfAbsent(id, key -> {
            var item = new HashMap<>(describe.apply(key));
            // JEI identifies these display-only stacks by model. Keep PDC on the actual catalog items.
            item.remove("pdc");
            item.remove("count");
            return Map.copyOf(item);
        });
        if (amount == 1) return template;
        var counted = new HashMap<>(template);
        counted.put("count", amount);
        return Map.copyOf(counted);
    }
}
