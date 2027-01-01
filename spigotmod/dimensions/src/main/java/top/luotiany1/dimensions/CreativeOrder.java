package top.luotiany1.dimensions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import top.luotiany1.mcqq.crossplay.GalRegistry;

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

    record Catalog<T>(Map<String, T> entries, int blockCount) {}

    /** Keep the curated order first within each section, then append searchable variants by ID. */
    static <T> Catalog<T> catalog(GalRegistry registry, Map<String, T> templates, Map<String, T> creative) {
        var ordered = new LinkedHashMap<String, T>();
        int blocks = 0;
        for (var kind : List.of(GalRegistry.Kind.BLOCK, GalRegistry.Kind.ITEM)) {
            for (var key : creative.keySet()) {
                var entry = registry.find(key);
                if (entry == null || entry.kind() == GalRegistry.Kind.ENTITY) {
                    throw new IllegalStateException("Unregistered creative item " + key);
                }
                if (entry.kind() == kind) ordered.put(key, creative.get(key));
            }
            for (var entry : registry.entries()) {
                if (entry.kind() != kind) continue;
                var stack = templates.get(entry.id());
                if (stack == null) throw new IllegalStateException("Missing catalog template " + entry.id());
                ordered.putIfAbsent(entry.id(), stack);
            }
            if (kind == GalRegistry.Kind.BLOCK) blocks = ordered.size();
        }
        return new Catalog<>(ordered, blocks);
    }
}
