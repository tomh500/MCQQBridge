package top.luotiany1.dimensions;

import java.util.List;
import java.util.stream.IntStream;
import java.nio.charset.StandardCharsets;
import com.google.gson.JsonParser;

public final class CatalogPagesTest {
    public static void main(String[] args) {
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
}
