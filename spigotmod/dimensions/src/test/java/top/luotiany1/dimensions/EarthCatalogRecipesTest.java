package top.luotiany1.dimensions;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;

public final class EarthCatalogRecipesTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    public static void main(String[] args) {
        var cached = new HashSet<String>();
        var entries = EarthCatalogRecipes.encode("example", id -> {
            check(cached.add(id));
            if (Character.isUpperCase(id.charAt(0))) return Map.of("item", "minecraft:" + id.toLowerCase(Locale.ROOT));
            return Map.of("id", "example:" + id, "name", id, "item", "minecraft:paper", "pdc", Map.of("tag", 1));
        });
        int smelting = EarthRecipeBook.FURNACE.size() + EarthOres.Ore.values().length - 1;
        check(entries.size() == EarthRecipeBook.TABLE.size() + 3 * smelting
                + 2 * EarthRecipeBook.COMPRESSOR.size() + EarthRecipeBook.CIRCUITS.size() + 12
                + 11 /* mining */ + 3 * EarthOxygen.Tank.values().length + 7 /* fuel and power */);
        var configured = EarthCatalogRecipes.encode("example", id -> Map.of("item", id),
                ore -> ore != EarthOres.Ore.TIN, true, false).stream().map(r -> r.get("id")).toList();
        check(!configured.contains("example:earth/mine/earth_tin_ore"));
        check(configured.contains("example:smelt_earth_tin_ore"));
        check(configured.contains("example:earth/mine/prospecting_tin"));
        check(!configured.contains("example:earth/collect/core_bucket_oil"));
        var recipes = new HashMap<String, JsonObject>();
        var json = new Gson().toJson(entries);
        check(!json.contains("\"pdc\""));
        for (var element : JsonParser.parseString(json).getAsJsonArray()) {
            var recipe = element.getAsJsonObject();
            String key = recipe.get("id").getAsString();
            check(key.matches("example:[a-z0-9_./-]+") && recipes.put(key, recipe) == null);
            var inputs = recipe.getAsJsonArray("inputs");
            check(inputs.size() > 0 && inputs.size() <= 9);
            for (var slot : inputs) check(slot.getAsJsonArray().size() <= 128);
            check(recipe.getAsJsonObject("output").has("item") && !recipe.get("label").getAsString().isBlank());
            if (recipe.get("type").getAsString().equals("crafting_shaped")) check(inputs.size() == 9);
        }
        var wire = recipes.get("example:earth/aluminum_wire");
        check(wire.getAsJsonObject("output").get("count").getAsInt() == 6);
        check(wire.getAsJsonArray("inputs").get(0).getAsJsonArray().size() == 16);
        var heavy = recipes.get("example:earth/heavy_aluminum_wire_2").getAsJsonArray("inputs");
        check(heavy.get(1).getAsJsonArray().size() == 0 && heavy.get(6).getAsJsonArray().size() == 16);
        check(!recipes.containsKey("example:smelt_earth_copper_ore"));
        var ore = recipes.get("example:smelt_earth_tin_ore");
        check(ore.get("type").getAsString().equals("smelting") && ore.get("ticks").getAsInt() == 200);
        var rocket = recipes.get("example:earth/nasa/legacy_rocket_tier2_54cargo").getAsJsonArray("inputs");
        check(rocket.get(1).getAsJsonArray().get(0).getAsJsonObject().get("count").getAsInt() == 10);
        check(rocket.get(5).getAsJsonArray().get(0).getAsJsonObject().get("count").getAsInt() == 3);
        check(rocket.get(6).getAsJsonArray().get(0).getAsJsonObject().get("id").getAsString()
                .equals("example:" + EarthMachines.SCHEMATIC_T2));
        check(recipes.get("example:earth/nasa/legacy_moon_buggy").toString().contains(EarthBuggy.SCHEMATIC));
        check(recipes.get("example:earth/arc/earth_tin_ore").getAsJsonObject("output").get("count").getAsInt() == 2);
        check(recipes.get("example:earth/arc/legacy_tin_canister").getAsJsonObject("output").get("count").getAsInt() == 3);
        check(recipes.get("example:earth/electric/earth_tin_ore").get("ticks").getAsInt() == 130);
        check(recipes.get("example:earth/mine/silicon").getAsJsonObject("output").get("id").getAsString()
                .equals("example:legacy_raw_silicon"));
        check(recipes.get("example:earth/refine/legacy_fuel_canister_full").get("ticks").getAsInt() == 2000);
        for (var tank : EarthOxygen.Tank.values()) {
            var recipe = recipes.get("example:earth/fill/" + tank.full);
            check(recipe.getAsJsonArray("inputs").toString().contains(tank.empty));
            check(recipe.getAsJsonObject("output").get("id").getAsString().equals("example:" + tank.full));
        }
        var pages = LunarMaterials.pages("example", java.util.List.of(), 0, entries);
        check(pages.stream().mapToInt(bytes -> JsonParser.parseString(new String(bytes, java.nio.charset.StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonArray("recipes").size()).sum() == entries.size());
        System.out.println("PASS " + recipes.size() + " recipe IDs, item counts, categories, empty slots and variants");
    }
}
