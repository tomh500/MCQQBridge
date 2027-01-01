package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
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
        var config = plugin.getConfig();
        return encode(new NamespacedKey(plugin, "earth").getNamespace(), id -> describe.apply(
                Character.isUpperCase(id.charAt(0)) ? new ItemStack(Material.valueOf(id)) : plugin.earthItem(id, 1)),
                ore -> config.getBoolean("earth-ores." + ore.metal + ".enabled", true),
                !config.getString("prospecting.world-name", "").isBlank(), config.getDouble("earth-oil.factor", 1.8) > 0);
    }

    static List<Map<String, Object>> encode(String namespace, Function<String, Map<String, Object>> describe) {
        return encode(namespace, describe, ore -> true, false, true);
    }

    static List<Map<String, Object>> encode(String namespace, Function<String, Map<String, Object>> describe,
                                            Predicate<EarthOres.Ore> enabled, boolean prospecting, boolean oil) {
        var catalog = new EarthCatalogRecipes(namespace, describe);
        catalog.collect();
        catalog.gathering(enabled, prospecting);
        catalog.processing(oil);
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
            smelt("earth/smelt_" + plan.inputs().getFirst(), plan);
        }
        for (var ore : EarthOres.Ore.values()) {
            if (ore != EarthOres.Ore.SILICON) smelt("smelt_" + ore.id,
                    new Plan("legacy_ingot_" + ore.metal, 1, "", List.of(ore.id)));
        }
        for (var plan : EarthRecipeBook.COMPRESSOR) {
            add("earth/compress/" + plan.output(), "压缩机 · 煤或木炭", "compressor", EarthMachines.Machine.PRESS.ticks, plan);
            add("earth/electric_compress/" + plan.output(), "电动压缩机", "electric_compressor",
                    EarthMachines.Machine.ELECTRIC.ticks, plan);
        }
        for (var plan : EarthRecipeBook.CIRCUITS) {
            add("earth/circuit/" + plan.output(), "电路板制造机", "circuit_fabricator",
                    EarthMachines.Machine.CIRCUIT.ticks, plan);
        }
        for (int chests = 0; chests <= 3; chests++) {
            String suffix = chests == 0 ? "" : "_" + (18 * chests) + "cargo";
            for (int tier = 1; tier <= 2; tier++) {
                var parts = new java.util.LinkedHashMap<String, Integer>();
                boolean second = tier == 2;
                var machine = second ? EarthMachines.Machine.NASA_T2 : EarthMachines.Machine.NASA;
                for (int i = 0; i < machine.inputs.length - 3; i++) {
                    parts.merge(EarthMachines.rocketPart(second, i), 1, Integer::sum);
                }
                parts.put("CHEST", chests);
                if (second) parts.put(EarthMachines.SCHEMATIC_T2, 1);
                assembly("legacy_rocket_tier" + tier + suffix, parts, second ? "NASA · 图纸解锁一次" : "NASA · 材料清单");
            }
            var buggy = new java.util.TreeMap<>(EarthBuggy.requirements(chests));
            buggy.put(EarthBuggy.SCHEMATIC, 1);
            assembly(EarthBuggy.outputId(chests), buggy, "NASA · 持图纸潜行右键");
        }
    }

    private void smelt(String path, Plan plan) {
        add(path, "熔炉", "smelting", 200, plan);
        String input = plan.inputs().getFirst();
        add("earth/electric/" + input, "电炉", "electric_furnace", EarthMachines.Machine.FURNACE.ticks, plan);
        int multiplier = EarthMachines.doubles(input, plan.output()) ? 2 : 1;
        add("earth/arc/" + input, "电弧炉", "electric_arc_furnace", EarthMachines.Machine.ARC.ticks,
                new Plan(plan.output(), multiplier * plan.amount(), "", plan.inputs()));
    }

    private void gathering(Predicate<EarthOres.Ore> enabled, boolean prospecting) {
        for (var ore : EarthOres.Ore.values()) {
            if (!enabled.test(ore)) continue;
            boolean silicon = ore == EarthOres.Ore.SILICON;
            String label = "地球 Y0-" + (ore.height - 1) + (silicon ? " · 精准采集" : " · 铁镐以上");
            add("earth/mine/" + ore.id, label, "mining", 0, new Plan(ore.id, 1, "", List.of("IRON_PICKAXE")));
        }
        add("earth/mine/silicon", "石镐以上 · 时运增产", "mining", 0,
                new Plan("legacy_raw_silicon", 1, "", List.of(EarthOres.Ore.SILICON.id, "STONE_PICKAXE")));
        add("earth/mine/breccia", "月面岩石 · 用镐开采", "mining", 0,
                new Plan("lunar_breccia", 1, "", List.of("STONE_PICKAXE")));
        if (prospecting) add("earth/mine/prospecting_tin", "勘探区 Y-38~-11 · 精准", "mining", 0,
                new Plan("lunar_tin_ore", 1, "", List.of("IRON_PICKAXE")));
        for (var mineral : List.of("copper", "tin", "crystal")) {
            String sample = mineral.equals("crystal") ? "lunar_crystal_shard" : "lunar_" + mineral + "_sample";
            String ore = "lunar_" + mineral + "_ore";
            add("earth/mine/" + ore, "月球 · 精准采集", "mining", 0,
                    new Plan(ore, 1, "", List.of("IRON_PICKAXE")));
            add("earth/mine/" + sample, "月球 · 普通挖掘量可变", "mining", 0,
                    new Plan(sample, 1, "", List.of(ore, "IRON_PICKAXE")));
        }
    }

    private void processing(boolean oilFields) {
        for (var tank : EarthOxygen.Tank.values()) {
            add("earth/fill/" + tank.full, "氧气压缩机 · 供氧供电", EarthOxygen.COMPRESSOR, 0,
                    new Plan(tank.full, 1, "", List.of(tank.empty)));
            add("earth/drain/" + tank.empty, "氧气解压机 · 通电排空", "oxygen_decompressor", 0,
                    new Plan(tank.empty, 1, "", List.of(tank.full)));
            add("earth/store/" + tank.empty, "储氧模块 · 排空", "oxygen_storage_module", 0,
                    new Plan(tank.empty, 1, "", List.of(tank.full)));
        }
        add("earth/charge/battery", "燃煤发电机 · 右键充电", "coal_generator", 0,
                new Plan("legacy_battery_full", 1, "", List.of("legacy_battery_empty")));
        add("earth/charge/grid", "电网或光伏板 · 充电", "power_grid", 0,
                new Plan("legacy_battery_full", 1, "", List.of("legacy_battery_empty")));
        add("earth/discharge/battery", "储能设备 · 放电", "energy_storage", 0,
                new Plan("legacy_battery_empty", 1, "", List.of("legacy_battery_full")));
        for (boolean bucket : List.of(true, false)) {
            String container = bucket ? "BUCKET" : "legacy_liquid_canister_empty";
            String oil = bucket ? "core_bucket_oil" : "legacy_oil_canister_full";
            String fuel = bucket ? "core_bucket_fuel" : "legacy_fuel_canister_full";
            if (oilFields) add("earth/collect/" + oil, "地球地下 · 右键原油", "collect", 0,
                    new Plan(oil, 1, "", List.of(container)));
            add("earth/refine/" + fuel, "炼油机 · 通电再灌装", "liquid_processor", 2 * EarthFluids.UNIT,
                    new Plan(fuel, 1, "", List.of(oil)));
        }
    }

    // NASA benches exceed nine slots. Group equal parts and show the required stack counts.
    private void assembly(String output, Map<String, Integer> parts, String label) {
        var slots = parts.entrySet().stream().filter(e -> e.getValue() > 0)
                .map(e -> List.of(stack(e.getKey(), e.getValue()))).toList();
        emit("earth/nasa/" + output, label, "nasa_workbench", 0, slots, stack(output, 1));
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
