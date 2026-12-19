package top.luotiany1.mcqq.crossplay;

/** A manifest digest attests to every requested registration, including each block item. */
final class GalNativeStatus {
    final int blocks, items, entities;
    boolean checked, rendered, failed;

    GalNativeStatus(GalRegistry registry) {
        int blockCount = 0, entityCount = 0;
        for (GalRegistry.Entry entry : registry.entries()) {
            if (entry.kind() == GalRegistry.Kind.BLOCK) blockCount++;
            if (entry.kind() == GalRegistry.Kind.ENTITY) {
                if (!"minecraft:item_display".equals(entry.carrier())) {
                    throw new IllegalArgumentException("Unsupported native entity carrier: " + entry.carrier());
                }
                entityCount++;
            }
        }
        blocks = blockCount;
        entities = entityCount;
        items = registry.entries().size() - entities;
    }

    boolean complete(int blockCount, int itemCount, int entityCount) {
        return !failed && checked && (entities == 0 || rendered) && items + entities > 0
                && blockCount == blocks && itemCount == items && entityCount == entities;
    }
}
