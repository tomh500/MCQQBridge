package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
    static void install(GalEndpoint<Minecraft> gal,
                        BiConsumer<EntityType<Display.ItemDisplay>, EntityRendererProvider<Display.ItemDisplay>> renderer) {
        var path = FabricLoader.getInstance().getConfigDir().resolve("mastergal/registry.tsv");
        GalRegistry manifest;
        try {
            manifest = GalRegistrySync.preload(path);
            checkAvailable(manifest);
        } catch (IOException | IllegalArgumentException failure) {
            java.util.logging.Logger.getLogger("Master").log(java.util.logging.Level.WARNING,
                    "Using compatibility mode for " + path, failure);
            return;
        }
        if (manifest.entries().isEmpty()) return;
        register(manifest, gal, renderer);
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

    private static void register(GalRegistry manifest, GalEndpoint<Minecraft> gal,
                                 BiConsumer<EntityType<Display.ItemDisplay>, EntityRendererProvider<Display.ItemDisplay>> renderer) {
        for (var entry : manifest.entries()) {
            var id = Identifier.parse(entry.id());
            switch (entry.kind()) {
                case BLOCK -> {
                    var key = ResourceKey.create(Registries.BLOCK, id);
                    var block = Registry.register(BuiltInRegistries.BLOCK, key,
                            new Block(BlockBehaviour.Properties.of().setId(key)));
                    var itemKey = ResourceKey.create(Registries.ITEM, id);
                    var item = new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix());
                    Registry.register(BuiltInRegistries.ITEM, itemKey, item);
                    if (!Item.BY_BLOCK.containsKey(block)) item.registerBlocks(Item.BY_BLOCK, item);
                }
                case ITEM -> {
                    var key = ResourceKey.create(Registries.ITEM, id);
                    Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key)));
                }
                case ENTITY -> {
                    var key = ResourceKey.create(Registries.ENTITY_TYPE, id);
                    var type = EntityType.Builder.<Display.ItemDisplay>of(Display.ItemDisplay::new, MobCategory.MISC)
                            .sized(0, 0).noSave().build(key);
                    Registry.register(BuiltInRegistries.ENTITY_TYPE, key, type);
                    renderer.accept(type, ItemDisplayRenderer::new);
                }
            }
        }
        gal.onRequest(GalRegistry.ACTION, (client, request) -> request.length == 0
                ? report(manifest).getBytes(StandardCharsets.US_ASCII) : null);
    }

    static String report(GalRegistry manifest) {
        for (var entry : manifest.entries()) {
            if (entry.kind() != GalRegistry.Kind.BLOCK) continue;
            var id = Identifier.parse(entry.id());
            var block = BuiltInRegistries.BLOCK.getValue(id);
            if (!(BuiltInRegistries.ITEM.getValue(id) instanceof BlockItem item)
                    || item.getBlock() != block || block.asItem() != item) return GalRegistry.COMPATIBILITY;
        }
        return manifest.digest();
    }

    private static final class ItemDisplayRenderer extends DisplayRenderer.ItemDisplayRenderer {
        ItemDisplayRenderer(EntityRendererProvider.Context context) {
            super(context);
        }
    }
}
