package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** Only an explicitly installed local manifest can change native registries, at startup. */
final class FabricNativeRegistry {
    record Binding(Block block, Item item, EntityType<Display.ItemDisplay> display) {}

    static List<Binding> install(GalEndpoint<Minecraft> gal,
                        BiConsumer<EntityType<Display.ItemDisplay>, EntityRendererProvider<Display.ItemDisplay>> renderer) {
        var path = FabricLoader.getInstance().getConfigDir().resolve("mastergal/registry.tsv");
        GalRegistry manifest;
        try {
            manifest = GalRegistrySync.preload(path);
            checkAvailable(manifest);
        } catch (IOException | IllegalArgumentException failure) {
            java.util.logging.Logger.getLogger("Master").log(java.util.logging.Level.WARNING,
                    "Using compatibility mode for " + path, failure);
            return List.of();
        }
        if (manifest.entries().isEmpty()) return List.of();
        var bindings = register(manifest, renderer);
        gal.onRequest(GalRegistry.ACTION, (client, request) -> request.length == 0
                ? report(manifest, bindings).getBytes(StandardCharsets.US_ASCII) : null);
        return bindings;
    }

    private static void checkAvailable(GalRegistry manifest) {
        // Vanilla registrations cannot be rolled back. Check every target before the first write.
        for (var entry : manifest.entries()) {
            var id = Identifier.parse(entry.id());
            boolean occupied = switch (entry.kind()) {
                case BLOCK -> BuiltInRegistries.BLOCK.containsKey(id) || BuiltInRegistries.ITEM.containsKey(id);
                case ITEM -> BuiltInRegistries.ITEM.containsKey(id);
                case ENTITY -> {
                    if (!"minecraft:item_display".equals(entry.carrier()))
                        throw new IllegalArgumentException("Unsupported native entity carrier: " + entry.carrier());
                    yield BuiltInRegistries.ENTITY_TYPE.containsKey(id);
                }
            };
            if (occupied) throw new IllegalArgumentException("Native registry ID already exists: " + id);
        }
    }

    private static List<Binding> register(GalRegistry manifest,
                                 BiConsumer<EntityType<Display.ItemDisplay>, EntityRendererProvider<Display.ItemDisplay>> renderer) {
        var bindings = new ArrayList<Binding>(manifest.entries().size());
        for (var entry : manifest.entries()) {
            var id = Identifier.parse(entry.id());
            switch (entry.kind()) {
                case BLOCK -> {
                    var key = ResourceKey.create(Registries.BLOCK, id);
                    var block = new Block(BlockBehaviour.Properties.of().setId(key));
                    Registry.register(BuiltInRegistries.BLOCK, key, block);
                    var itemKey = ResourceKey.create(Registries.ITEM, id);
                    var item = new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix());
                    Registry.register(BuiltInRegistries.ITEM, itemKey, item);
                    if (!Item.BY_BLOCK.containsKey(block)) item.registerBlocks(Item.BY_BLOCK, item);
                    bindings.add(new Binding(block, item, null));
                }
                case ITEM -> {
                    var key = ResourceKey.create(Registries.ITEM, id);
                    var item = new Item(new Item.Properties().setId(key));
                    Registry.register(BuiltInRegistries.ITEM, key, item);
                    bindings.add(new Binding(null, item, null));
                }
                case ENTITY -> {
                    var key = ResourceKey.create(Registries.ENTITY_TYPE, id);
                    var type = EntityType.Builder.<Display.ItemDisplay>of(Display.ItemDisplay::new, MobCategory.MISC)
                            .sized(0, 0).noSave().build(key);
                    Registry.register(BuiltInRegistries.ENTITY_TYPE, key, type);
                    renderer.accept(type, ItemDisplayRenderer::new);
                    bindings.add(new Binding(null, null, type));
                }
            }
        }
        return List.copyOf(bindings);
    }

    static String report(GalRegistry manifest, List<Binding> bindings) {
        if (bindings.isEmpty() || bindings.size() != manifest.entries().size()) return GalRegistry.COMPATIBILITY;
        for (int i = 0; i < bindings.size(); i++) {
            var entry = manifest.entries().get(i);
            var expected = bindings.get(i);
            var id = Identifier.parse(entry.id());
            // Defaulted registries may return a vanilla fallback for an unknown ID.
            boolean matches = switch (entry.kind()) {
                case BLOCK -> expected.block != null && expected.item instanceof BlockItem item
                        && BuiltInRegistries.BLOCK.containsKey(id) && BuiltInRegistries.ITEM.containsKey(id)
                        && BuiltInRegistries.BLOCK.getValue(id) == expected.block
                        && BuiltInRegistries.ITEM.getValue(id) == item
                        && item.getBlock() == expected.block && expected.block.asItem() == item;
                case ITEM -> expected.item != null && expected.item.getClass() == Item.class
                        && BuiltInRegistries.ITEM.containsKey(id) && BuiltInRegistries.ITEM.getValue(id) == expected.item;
                // The exact type carries the ItemDisplay factory and is the renderer's registration key.
                case ENTITY -> expected.display != null && "minecraft:item_display".equals(entry.carrier())
                        && BuiltInRegistries.ENTITY_TYPE.containsKey(id)
                        && BuiltInRegistries.ENTITY_TYPE.getValue(id) == expected.display
                        && expected.display.getCategory() == MobCategory.MISC && !expected.display.canSerialize();
            };
            if (!matches) return GalRegistry.COMPATIBILITY;
        }
        return manifest.digest();
    }

    private static final class ItemDisplayRenderer extends DisplayRenderer.ItemDisplayRenderer {
        ItemDisplayRenderer(EntityRendererProvider.Context context) {
            super(context);
        }
    }
}
