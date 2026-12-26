package top.luotiany1.dimensions;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.nio.charset.StandardCharsets;
import com.google.gson.JsonParser;
import top.luotiany1.mcqq.crossplay.GalRegistry;

public final class CatalogPagesTest {
    public static void main(String[] args) throws Exception {
        var templates = new java.util.HashMap<String, String>();
        templates.put("test:internal", "internal");
        for (var section : List.of(CreativeOrder.BLOCKS, CreativeOrder.ITEMS)) {
            for (String id : section) templates.put("test:" + id, id);
        }
        var selected = CreativeOrder.select("test", templates);
        assert !selected.containsKey("test:internal");
        assert List.copyOf(selected.values()).equals(java.util.stream.Stream.concat(
                CreativeOrder.BLOCKS.stream(), CreativeOrder.ITEMS.stream()).toList());
        assert CreativeOrder.BLOCKS.get(2).equals(RocketPlatform.PAD_ID);
        for (String id : CreativeOrder.ITEMS.subList(2, 7)) assert RocketPlatform.tierOne(id);
        var registry = new GalRegistry(List.of(
                new GalRegistry.Entry(GalRegistry.Kind.ITEM, "test:base", "minecraft:paper"),
                new GalRegistry.Entry(GalRegistry.Kind.ITEM, "test:alias", "minecraft:paper"),
                new GalRegistry.Entry(GalRegistry.Kind.BLOCK, "test:extra", "minecraft:stone"),
                new GalRegistry.Entry(GalRegistry.Kind.BLOCK, "test:rock", "minecraft:stone"),
                new GalRegistry.Entry(GalRegistry.Kind.ENTITY, "test:display", "minecraft:item_display")));
        var all = Map.of("test:base", "base", "test:alias", "alias", "test:extra", "extra", "test:rock", "rock");
        var visible = Map.of("test:rock", "rock", "test:base", "base");
        var complete = CreativeOrder.catalog(registry, all, visible);
        assert complete.blockCount() == 2;
        assert List.copyOf(complete.entries().values()).equals(List.of("rock", "extra", "base", "alias"));
        assert !visible.containsKey("test:alias");
        try {
            LunarMaterials.catalogEntry("test:alias", Map.of("id", "test:base"), false);
            throw new AssertionError("Duplicate model accepted");
        } catch (IllegalStateException expected) {
            assert expected.getMessage().contains("test:alias");
        }
        if (args.length == 1) checkRegistry(GalRegistry.load(java.nio.file.Path.of(args[0])));
        for (int size : new int[]{0, 1, 96, 97, 128, 437, 1536}) {
            var pages = LunarMaterials.pages("test", IntStream.range(0, size).boxed().toList(), size / 2, List.of(1));
            int next = 0;
            for (int i = 0; i < pages.size(); i++) {
                var json = JsonParser.parseString(new String(pages.get(i), StandardCharsets.UTF_8)).getAsJsonObject();
                assert json.get("page").getAsInt() == i;
                assert json.get("pages").getAsInt() == pages.size();
                assert json.get("block_count").getAsInt() == size / 2;
                assert json.getAsJsonArray("recipes").size() == (i == 0 ? 1 : 0);
                for (var entry : json.getAsJsonArray("items")) assert entry.getAsInt() == next++;
            }
            assert next == size;
        }
        var pages = LunarMaterials.pages("test", List.of(1, 2), 1, IntStream.range(0, 245).boxed().toList());
        int next = 0;
        for (var page : pages) {
            var json = JsonParser.parseString(new String(page, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var recipe : json.getAsJsonArray("recipes")) assert recipe.getAsInt() == next++;
        }
        assert next == 245;
    }

    private static void checkRegistry(GalRegistry registry) {
        var templates = new java.util.HashMap<String, Map<String, Object>>();
        for (var entry : registry.entries()) {
            if (entry.kind() != GalRegistry.Kind.ENTITY) {
                templates.put(entry.id(), Map.of("id", entry.id(), "item", entry.carrier(), "count", 1));
            }
        }
        String namespace = "shenggaladimensions";
        var creative = CreativeOrder.select(namespace, templates);
        var catalog = CreativeOrder.catalog(registry, templates, creative);
        var rows = CompatibilityItems.loadCatalog(CatalogPagesTest.class.getResourceAsStream("/compatibility-items.csv"));
        var steel = rows.stream().filter(e -> e.id().equals("legacy_compressed_steel")).findFirst().orElseThrow();
        assert steel.displayName().equals("压缩钢板");
        assert CompatibilityItems.hasOldLabel(steel, "基础组件 · 变体 9");
        assert CompatibilityItems.hasOldLabel(steel, "兼容物品 · 基础组件 · 变体 9");
        assert !CompatibilityItems.hasOldLabel(steel, "基础组件 · 变体 8");
        assert !CompatibilityItems.hasOldLabel(steel, "我的钢板");
        assert !CompatibilityItems.hasOldLabel(steel, steel.displayName());
        assert rows.stream().noneMatch(e -> e.displayName().startsWith("基础组件 · 变体 "));
        CompatibilityItems.removeDuplicateBases(namespace, catalog.entries(), creative.keySet(), rows);
        assert catalog.entries().containsKey(namespace + ":legacy_heavy_plating_tier1");
        assert !catalog.entries().containsKey(namespace + ":core_heavy_plating_tier1");
        assert catalog.entries().containsKey(namespace + ":core_oil_extractor");
        assert catalog.entries().keySet().containsAll(creative.keySet());
        EarthCatalogRecipes.encode(namespace, id -> {
            if (!Character.isUpperCase(id.charAt(0))) {
                assert catalog.entries().containsKey(namespace + ":" + id) : id;
            }
            return Map.of("id", namespace + ":" + id, "count", 1);
        });
        var items = catalog.entries().entrySet().stream().map(e ->
                LunarMaterials.catalogEntry(e.getKey(), e.getValue(), creative.containsKey(e.getKey()))).toList();
        var pages = LunarMaterials.pages(namespace, items, catalog.blockCount(), List.of());
        var seen = new java.util.HashSet<String>();
        var shown = new java.util.ArrayList<String>();
        for (var bytes : pages) {
            var frame = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            assert bytes.length <= 65536 && frame.getAsJsonArray("items").size() <= 128;
            for (var json : frame.getAsJsonArray("items")) {
                var item = json.getAsJsonObject();
                String id = item.get("id").getAsString();
                assert seen.add(id);
                assert (registry.find(id).kind() == GalRegistry.Kind.BLOCK) == (seen.size() <= catalog.blockCount());
                if (!item.has("creative") || item.get("creative").getAsBoolean()) shown.add(id);
            }
        }
        assert seen.equals(catalog.entries().keySet()) && shown.equals(List.copyOf(creative.keySet()));
        assert templates.size() - seen.size() == 24 : templates.size() - seen.size();
        System.out.println("Searchable " + items.size() + ", blocks " + catalog.blockCount()
                + ", creative " + shown.size() + ", item-only pages " + pages.size());
    }
}
