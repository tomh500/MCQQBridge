package top.luotiany1.mcqq.crossplay;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import io.netty.buffer.Unpooled;
import io.netty.buffer.ByteBufUtil;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundPickItemFromBlockPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemFromEntityPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/** Standalone JVM only. The loader's config directory must be an empty temporary directory. */
public final class NativeRegistryTest {
    private static byte[] pickBytes() {
        var buffer = Unpooled.buffer();
        try {
            var block = new ServerboundPickItemFromBlockPacket(new BlockPos(-11, 64, 249), false);
            var entity = new ServerboundPickItemFromEntityPacket(541, true);
            ServerboundPickItemFromBlockPacket.STREAM_CODEC.encode(buffer, block);
            ServerboundPickItemFromEntityPacket.STREAM_CODEC.encode(buffer, entity);
            byte[] bytes = ByteBufUtil.getBytes(buffer);
            if (!block.equals(ServerboundPickItemFromBlockPacket.STREAM_CODEC.decode(buffer))
                    || !entity.equals(ServerboundPickItemFromEntityPacket.STREAM_CODEC.decode(buffer)) || buffer.isReadable())
                throw new AssertionError("Pick packets did not round trip");
            return bytes;
        } finally {
            buffer.release();
        }
    }

    public static void main(String[] args) throws Exception {
        var directory = Files.createTempDirectory("native-");
        var loader = FabricLoader.getInstance();
        var setDir = loader.getClass().getDeclaredMethod("setGameDir", Path.class);
        setDir.setAccessible(true);
        setDir.invoke(loader, directory);
        SharedConstants.tryDetectVersion();
        // Replicate the pre-freeze registration phase without starting a game or a server.
        var started = Bootstrap.class.getDeclaredField("isBootstrapped");
        started.setAccessible(true);
        started.setBoolean(null, true);
        Object builder = null;
        try {
            var field = BuiltInRegistries.class.getDeclaredField("BUILDER");
            field.setAccessible(true);
            builder = field.get(null);
        } catch (NoSuchFieldException older) {
            // In 26.2 and 26.3 the static registry class populates itself.
        }
        Class<?> registry = builder == null ? BuiltInRegistries.class : builder.getClass();
        var populate = registry.getDeclaredMethod("createContents");
        populate.setAccessible(true);
        populate.invoke(builder);
        int stone = BuiltInRegistries.BLOCK.getId(Blocks.STONE);
        int stick = BuiltInRegistries.ITEM.getId(Items.STICK);
        var vanilla = BuiltInRegistries.ENTITY_TYPE.get(Identifier.parse("minecraft:item_display")).orElseThrow().value();
        int display = BuiltInRegistries.ENTITY_TYPE.getId(vanilla);
        byte[] before = pickBytes();
        var gal = new GalEndpoint<Minecraft>(true, (peer, bytes) -> {}, error -> { throw error; });
        var renders = new ArrayList<EntityType<?>>();
        FabricNativeRegistry.install(gal, (type, renderer) -> renders.add(type));
        var block = Identifier.parse("probe:block");
        var item = Identifier.parse("probe:item");
        var entity = Identifier.parse("probe:entity");
        if (BuiltInRegistries.BLOCK.containsKey(block) || !renders.isEmpty()) throw new AssertionError();
        var path = Files.createDirectories(loader.getConfigDir().resolve("mastergal")).resolve("registry.tsv");
        Files.writeString(path, "invalid");
        FabricNativeRegistry.install(gal, (type, renderer) -> renders.add(type));
        Files.writeString(path, "BLOCK\tprobe:block\tminecraft:stone\nITEM\tprobe:item\tminecraft:stick\n"
                + "ENTITY\tprobe:entity\tminecraft:item_display\n");
        System.setProperty("master.registry.sha256", "0".repeat(64));
        try {
            FabricNativeRegistry.install(gal, (type, renderer) -> renders.add(type));
        } finally {
            System.clearProperty("master.registry.sha256");
        }
        if (BuiltInRegistries.BLOCK.containsKey(block) || !renders.isEmpty())
            throw new AssertionError("Mismatched manifest was installed");
        Files.writeString(path, "BLOCK\tprobe:block\tminecraft:stone\nITEM\tprobe:item\tminecraft:stick\n"
                + "ENTITY\tprobe:z_last\tminecraft:armor_stand\n");
        FabricNativeRegistry.install(gal, (type, renderer) -> renders.add(type));
        if (BuiltInRegistries.BLOCK.containsKey(block) || BuiltInRegistries.ITEM.containsKey(block)
                || BuiltInRegistries.ITEM.containsKey(item) || !renders.isEmpty()
                || BuiltInRegistries.ENTITY_TYPE.containsKey(Identifier.parse("probe:z_last")))
            throw new AssertionError("Unsupported carrier left partial registrations");
        Files.writeString(path, "BLOCK\tprobe:block\tminecraft:stone\nITEM\tprobe:item\tminecraft:stick\n"
                + "ENTITY\tprobe:entity\tminecraft:item_display\n");
        Files.writeString(path, "BLOCK\tprobe:other_block\tminecraft:stone\nITEM\tprobe:other_item\tminecraft:stick\n"
                + "ENTITY\tprobe:other_entity\tminecraft:item_display\n", java.nio.file.StandardOpenOption.APPEND);
        var bindings = FabricNativeRegistry.install(gal, (type, renderer) -> renders.add(type));
        if (renders.size() != 2 || renders.getFirst() != BuiltInRegistries.ENTITY_TYPE.getValue(entity))
            throw new AssertionError("Missing display renderer binding");
        if (!BuiltInRegistries.ITEM.containsKey(item)
                || !(BuiltInRegistries.ITEM.getValue(block) instanceof BlockItem stack)
                || stack.getBlock() != BuiltInRegistries.BLOCK.getValue(block)
                || stack.getBlock().asItem() != stack)
            throw new AssertionError("Wrong item or block mapping");
        var manifest = GalRegistrySync.preload(path);
        if (!manifest.digest().equals(FabricNativeRegistry.report(manifest, bindings)))
            throw new AssertionError("Native registration not reported");
        for (int i = 0; i < bindings.size(); i++) {
            var entry = manifest.entries().get(i);
            var missing = new GalRegistry(List.of(new GalRegistry.Entry(
                    entry.kind(), "probe:missing", entry.carrier())));
            if (!GalRegistry.COMPATIBILITY.equals(FabricNativeRegistry.report(missing, List.of(bindings.get(i)))))
                throw new AssertionError("Missing ID reported as native: " + entry.id());
            for (int j = 0; j < bindings.size(); j++) {
                if (i == j) continue;
                var replaced = new ArrayList<>(bindings);
                replaced.set(i, bindings.get(j));
                if (!GalRegistry.COMPATIBILITY.equals(FabricNativeRegistry.report(manifest, replaced)))
                    throw new AssertionError("Replaced object reported as native: " + entry.id());
            }
        }
        if (!GalRegistry.COMPATIBILITY.equals(FabricNativeRegistry.report(manifest, List.of())))
            throw new AssertionError("Empty bindings reported as native");
        if (BuiltInRegistries.BLOCK.getId(Blocks.STONE) != stone || BuiltInRegistries.ITEM.getId(Items.STICK) != stick
                || BuiltInRegistries.ENTITY_TYPE.getId(vanilla) != display)
            throw new AssertionError("Vanilla ID changed");
        if (!Arrays.equals(before, pickBytes())) throw new AssertionError("Pick bytes changed");
        Files.writeString(path, "BLOCK\tprobe:another\tminecraft:stone\nITEM\tprobe:item\tminecraft:stick\n");
        FabricNativeRegistry.install(gal, (type, renderer) -> renders.add(type));
        if (BuiltInRegistries.BLOCK.containsKey(Identifier.parse("probe:another")))
            throw new AssertionError("Conflict left partial registrations");
        Files.delete(path);
        Files.delete(path.getParent());
        Files.delete(loader.getConfigDir());
        Files.delete(directory);
        System.out.println("PASS native registrations, fallback, vanilla IDs and pick packets");
    }
}
