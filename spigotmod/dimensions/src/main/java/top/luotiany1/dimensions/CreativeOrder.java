package top.luotiany1.dimensions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class CreativeOrder {
    static final List<String> BLOCKS = CreativeBlocks.IDS;
    static final List<String> ITEMS = CreativeItems.IDS;

    static <T> Map<String, T> select(String namespace, Map<String, T> templates) {
        var result = new LinkedHashMap<String, T>();
        for (var section : List.of(BLOCKS, ITEMS)) {
            for (String id : section) {
                String key = namespace + ":" + id;
                T entry = templates.get(key);
                if (entry == null) throw new IllegalStateException("Missing creative item " + key);
                if (result.put(key, entry) != null) throw new IllegalStateException("Duplicate creative item " + key);
            }
        }
        return result;
    }
}
