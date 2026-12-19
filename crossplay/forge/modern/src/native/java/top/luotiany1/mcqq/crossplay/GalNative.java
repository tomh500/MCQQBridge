package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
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
import org.slf4j.LoggerFactory;

/** Local definitions are read once. Only the loader's registration callbacks mutate registries. */
final class GalNative {
    private final GalRegistry manifest;
    private final Map<Identifier, Block> blocks = new LinkedHashMap<>();
    private final Map<Identifier, Item> items = new LinkedHashMap<>();
    private final Map<Identifier, EntityType<Display.ItemDisplay>> entities = new LinkedHashMap<>();
    private final GalNativeStatus status;

    static GalNative load(Path config, GalEndpoint<Minecraft> endpoint) {
        try {
            GalRegistry definitions = GalRegistrySync.preload(config.resolve("mastergal/registry.tsv"));
            if (definitions.entries().isEmpty()) return null;
            GalNative state = new GalNative(definitions);
            endpoint.onRequest(GalRegistry.ACTION, (client, payload) ->
                    payload.length == 0 ? (state.ready() ? definitions.digest() : GalRegistry.COMPATIBILITY)
                            .getBytes(StandardCharsets.US_ASCII) : null);
            return state;
        } catch (IOException | IllegalArgumentException invalid) {
            LoggerFactory.getLogger("MasterGAL").warn("Cannot load local native registry", invalid);
            return null;
        }
    }

    private GalNative(GalRegistry manifest) {
        this.manifest = manifest;
        this.status = new GalNativeStatus(manifest);
    }

    boolean needsRenderer() {
        return status.entities > 0;
    }

    void disable(Throwable cause) {
        status.failed = true;
        LoggerFactory.getLogger("MasterGAL").warn("Native registration unavailable, using carrier fallback", cause);
    }

    private boolean available() {
        if (status.failed) return false;
        if (status.checked) return true;
        for (GalRegistry.Entry entry : manifest.entries()) {
            Identifier id = Identifier.parse(entry.id());
            if (entry.kind() == GalRegistry.Kind.ENTITY ? BuiltInRegistries.ENTITY_TYPE.containsKey(id)
                    : BuiltInRegistries.ITEM.containsKey(id)
                    || entry.kind() == GalRegistry.Kind.BLOCK && BuiltInRegistries.BLOCK.containsKey(id)) {
                disable(new IllegalArgumentException("Registry ID already in use: " + id));
                return false;
            }
        }
        status.checked = true;
        return true;
    }

    void registerBlocks(BiConsumer<Identifier, Block> register) {
        if (!available()) return;
        for (GalRegistry.Entry entry : manifest.entries()) {
            if (entry.kind() != GalRegistry.Kind.BLOCK) continue;
            Identifier id = Identifier.parse(entry.id());
            Block block = new Block(BlockBehaviour.Properties.of().setId(ResourceKey.create(Registries.BLOCK, id)));
            register.accept(id, block);
            blocks.put(id, block);
        }
    }

    void registerItems(BiConsumer<Identifier, Item> register) {
        if (!available()) return;
        if (blocks.size() != status.blocks) {
            disable(new IllegalStateException("Missing block registrations before item phase"));
            return;
        }
        for (GalRegistry.Entry entry : manifest.entries()) {
            if (entry.kind() == GalRegistry.Kind.ENTITY) continue;
            Identifier id = Identifier.parse(entry.id());
            Item.Properties properties = new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id));
            Item item = entry.kind() == GalRegistry.Kind.BLOCK
                    ? new BlockItem(java.util.Objects.requireNonNull(blocks.get(id), entry.id()), properties.useBlockDescriptionPrefix())
                    : new Item(properties);
            register.accept(id, item);
            items.put(id, item);
        }
    }

    void registerEntities(BiConsumer<Identifier, EntityType<?>> register) {
        if (!needsRenderer() || !available()) return;
        for (GalRegistry.Entry entry : manifest.entries()) {
            if (entry.kind() != GalRegistry.Kind.ENTITY) continue;
            Identifier id = Identifier.parse(entry.id());
            EntityType<Display.ItemDisplay> type = EntityType.Builder.<Display.ItemDisplay>of(
                    Display.ItemDisplay::new, MobCategory.MISC).sized(0.0f, 0.0f).noSummon().noSave()
                    .build(ResourceKey.create(Registries.ENTITY_TYPE, id));
            register.accept(id, type);
            entities.put(id, type);
        }
    }

    void finish(Consumer<EntityType<Display.ItemDisplay>> renderer) {
        if (status.failed) return;
        if (entities.size() != status.entities) {
            disable(new IllegalStateException("Missing native entities before renderer phase"));
            return;
        }
        try {
            entities.values().forEach(renderer);
            status.rendered = true;
        } catch (RuntimeException | LinkageError error) {
            disable(error);
        }
    }

    private boolean ready() {
        if (!status.complete(blocks.size(), items.size(), entities.size())) return false;
        return blocks.entrySet().stream().allMatch(e -> BuiltInRegistries.BLOCK.getValue(e.getKey()) == e.getValue()
                        && e.getValue().asItem() == items.get(e.getKey()))
                && items.entrySet().stream().allMatch(e -> BuiltInRegistries.ITEM.getValue(e.getKey()) == e.getValue())
                && entities.entrySet().stream().allMatch(e -> BuiltInRegistries.ENTITY_TYPE.getValue(e.getKey()) == e.getValue());
    }

    static final class RendererFactory implements EntityRendererProvider<Display.ItemDisplay> {
        @Override public Renderer create(EntityRendererProvider.Context context) {
            return new Renderer(context);
        }
    }

    static final class Renderer extends DisplayRenderer.ItemDisplayRenderer {
        Renderer(EntityRendererProvider.Context context) { super(context); }
    }
}
