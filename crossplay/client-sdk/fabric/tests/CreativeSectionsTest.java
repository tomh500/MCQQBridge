package top.luotiany1.mcqq.clientsdk;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.stream.IntStream;

public final class CreativeSectionsTest {
    public static void main(String[] args) {
        var all = IntStream.range(0, 437).boxed().toList();
        var data = new JsonObject();
        var old = CreativeSections.parse(data, all.size());
        if (!old.select(all, true).isEmpty() || !old.select(all, false).equals(all))
            throw new AssertionError("Legacy catalog");
        data.addProperty("block_count", 190);
        data.addProperty("blocks_title", "Custom blocks");
        data.addProperty("items_title", "Custom items");
        var split = CreativeSections.parse(data, all.size());
        if (!split.select(all, true).equals(all.subList(0, 190))
                || !split.select(all, false).equals(all.subList(190, 437))
                || !CreativeSections.title(true, List.of(split)).equals("Custom blocks")
                || !CreativeSections.title(false, List.of(split)).equals("Custom items")
                || !CreativeSections.title(true, List.of(split, old)).equals("服务器方块")
                || !CreativeSections.title(false, List.of(split, old)).equals("服务器物品"))
            throw new AssertionError("Catalog order or titles");
        for (Number value : List.of(-1, 438, 1.5)) {
            data.addProperty("block_count", value);
            try {
                CreativeSections.parse(data, all.size());
                throw new AssertionError("Accepted invalid boundary " + value);
            } catch (IllegalArgumentException expected) { }
        }
        System.out.println("PASS creative catalog groups, titles, legacy and invalid boundaries");
    }
}
