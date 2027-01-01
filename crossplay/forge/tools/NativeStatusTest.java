package top.luotiany1.mcqq.crossplay;

import java.util.Arrays;
import java.util.Collections;

/** Pure lifecycle checks shared by the Forge and NeoForge bootstrap implementations. */
public final class NativeStatusTest {
    public static void main(String[] args) {
        GalRegistry.Entry block = new GalRegistry.Entry(GalRegistry.Kind.BLOCK, "demo:block", "minecraft:stone");
        GalRegistry.Entry item = new GalRegistry.Entry(GalRegistry.Kind.ITEM, "demo:item", "minecraft:paper");
        GalRegistry.Entry entity = new GalRegistry.Entry(GalRegistry.Kind.ENTITY, "demo:marker", "minecraft:item_display");
        GalNativeStatus plain = new GalNativeStatus(new GalRegistry(Arrays.asList(block, item)));
        assert !plain.complete(1, 2, 0);
        plain.checked = true;
        assert !plain.complete(0, 2, 0);
        assert !plain.complete(1, 1, 0);
        assert plain.complete(1, 2, 0);
        GalNativeStatus mixed = new GalNativeStatus(new GalRegistry(Arrays.asList(block, entity)));
        mixed.checked = true;
        assert !mixed.complete(1, 1, 1);
        mixed.rendered = true;
        assert !mixed.complete(1, 1, 0);
        assert mixed.complete(1, 1, 1);
        mixed.failed = true;
        assert !mixed.complete(1, 1, 1);
        GalNativeStatus empty = new GalNativeStatus(new GalRegistry(Collections.emptyList()));
        empty.checked = true;
        assert !empty.complete(0, 0, 0);
        try {
            new GalNativeStatus(new GalRegistry(Arrays.asList(item,
                    new GalRegistry.Entry(GalRegistry.Kind.ENTITY, "demo:other", "minecraft:armor_stand"))));
            throw new AssertionError("Unsupported renderer accepted");
        } catch (IllegalArgumentException expected) {
            assert expected.getMessage().contains("minecraft:armor_stand");
        }
        System.out.println("PASS native phase, renderer, carrier and block-item readiness");
    }
}
