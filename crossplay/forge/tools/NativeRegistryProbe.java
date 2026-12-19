package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;

/**
 * Run in a fresh JVM with one ForgeMaster or NeoForgeMaster universal JAR and vanilla client libraries.
 * Exercises the shared callbacks before registry freeze. No loader, game window or network is started.
 */
public final class NativeRegistryProbe {
    private static final String MANIFEST = "BLOCK\tprobe:block\tminecraft:stone\nITEM\tprobe:item\tminecraft:stick\n"
            + "ENTITY\tprobe:entity\tminecraft:item_display\n";

    private final GalEndpoint<Minecraft> server;
    private final GalEndpoint<Minecraft> client;
    private final GalNative nativeState;

    private NativeRegistryProbe(Path config) {
        server = new GalEndpoint<>(false, this::toClient, error -> { throw error; });
        client = new GalEndpoint<>(true, server::receive, error -> { throw error; });
        nativeState = GalNative.load(config, client);
        client.begin(null);
        expect(GalRegistry.COMPATIBILITY);
    }

    private void toClient(Minecraft peer, byte[] payload) {
        client.receive(peer, payload);
    }

    private void expect(String response) {
        byte[] reply = server.request(null, GalRegistry.ACTION, new byte[0]).join();
        if (!response.equals(new String(reply, StandardCharsets.US_ASCII))) throw new AssertionError("Registry response");
    }

    private static void bootstrap() throws Exception {
        SharedConstants.tryDetectVersion();
        var started = Bootstrap.class.getDeclaredField("isBootstrapped");
        started.setAccessible(true);
        started.setBoolean(null, true);
        Object builder = null;
        try {
            var field = BuiltInRegistries.class.getDeclaredField("BUILDER");
            field.setAccessible(true);
            builder = field.get(null);
        } catch (NoSuchFieldException older) {
            // 26.2 and 26.3 populate registries directly.
        }
        var type = builder == null ? BuiltInRegistries.class : builder.getClass();
        var populate = type.getDeclaredMethod("createContents");
        populate.setAccessible(true);
        populate.invoke(builder);
    }

    private static <T> void snapshot(Map<String, Integer> ids, String kind, Registry<T> registry) {
        for (Identifier key : registry.keySet()) {
            if (key.getNamespace().equals("minecraft")) ids.put(kind + key, registry.getId(registry.getValue(key)));
        }
    }

    private static Map<String, Integer> vanilla() {
        var ids = new LinkedHashMap<String, Integer>();
        snapshot(ids, "block/", BuiltInRegistries.BLOCK);
        snapshot(ids, "item/", BuiltInRegistries.ITEM);
        snapshot(ids, "entity/", BuiltInRegistries.ENTITY_TYPE);
        return ids;
    }

    private static void run(Path config, Path file) throws Exception {
        var before = vanilla();
        if (before.size() < 2000) throw new AssertionError("Incomplete vanilla bootstrap");
        if (new NativeRegistryProbe(config).nativeState != null) throw new AssertionError("Missing manifest");
        Files.writeString(file, MANIFEST.replace("item_display", "armor_stand"));
        if (new NativeRegistryProbe(config).nativeState != null) throw new AssertionError("Unsupported renderer");
        Files.writeString(file, MANIFEST);
        var outOfOrder = new NativeRegistryProbe(config);
        outOfOrder.nativeState.registerItems((id, item) -> { throw new AssertionError("Missing block phase"); });
        outOfOrder.expect(GalRegistry.COMPATIBILITY);

        var success = new NativeRegistryProbe(config);
        var state = success.nativeState;
        state.registerBlocks((id, block) -> Registry.register(BuiltInRegistries.BLOCK, id, block));
        state.registerItems((id, item) -> {
            Registry.register(BuiltInRegistries.ITEM, id, item);
            // Mirror the block-item association performed by the loader's item registration hook.
            if (item instanceof BlockItem block) block.registerBlocks(Item.BY_BLOCK, item);
        });
        state.registerEntities((id, type) -> Registry.register(BuiltInRegistries.ENTITY_TYPE, id, type));
        success.expect(GalRegistry.COMPATIBILITY);
        var renderers = new ArrayList<EntityType<?>>();
        state.finish(renderers::add);
        var block = Identifier.parse("probe:block");
        var item = Identifier.parse("probe:item");
        var entity = Identifier.parse("probe:entity");
        if (!BuiltInRegistries.BLOCK.containsKey(block) || !BuiltInRegistries.ITEM.containsKey(item)
                || !(BuiltInRegistries.ITEM.getValue(block) instanceof BlockItem blockItem)
                || blockItem.getBlock() != BuiltInRegistries.BLOCK.getValue(block)
                || blockItem.getBlock().asItem() != blockItem || !BuiltInRegistries.ENTITY_TYPE.containsKey(entity)
                || renderers.size() != 1 || renderers.getFirst() != BuiltInRegistries.ENTITY_TYPE.getValue(entity))
            throw new AssertionError("Missing native registration");
        success.expect(GalRegistry.load(file).digest());

        Files.writeString(file, MANIFEST.replace("probe:block", "probe:another"));
        var conflict = new NativeRegistryProbe(config);
        conflict.nativeState.registerBlocks((id, value) -> { throw new AssertionError("Partial registration"); });
        conflict.expect(GalRegistry.COMPATIBILITY);
        Files.writeString(file, "ENTITY\tprobe:failed\tminecraft:item_display\n");
        var failed = new NativeRegistryProbe(config);
        failed.nativeState.registerEntities((id, type) -> Registry.register(BuiltInRegistries.ENTITY_TYPE, id, type));
        failed.nativeState.finish(type -> { throw new IllegalStateException("Simulated renderer failure"); });
        failed.expect(GalRegistry.COMPATIBILITY);
        if (!before.equals(vanilla())) throw new AssertionError("Vanilla numeric registry IDs changed");
        System.out.println("PASS " + SharedConstants.getCurrentVersion().id() + " " + before.size()
                + " vanilla IDs, native block/item/entity, digest and compatibility fallback");
    }

    public static void main(String[] args) throws Exception {
        bootstrap();
        Path config = Files.createTempDirectory(Path.of("."), "native-probe-");
        Path file = Files.createDirectory(config.resolve("mastergal")).resolve("registry.tsv");
        try {
            run(config, file);
        } finally {
            Files.deleteIfExists(file);
            Files.delete(file.getParent());
            Files.delete(config);
        }
    }
}
