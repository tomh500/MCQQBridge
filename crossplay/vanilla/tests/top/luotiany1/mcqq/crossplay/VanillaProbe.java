package top.luotiany1.mcqq.crossplay;

import io.netty.buffer.Unpooled;
import java.lang.classfile.ClassFile;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarFile;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.Identifier;

/** Runs codecs and class verification only; does not construct or launch a game/server. */
public final class VanillaProbe {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        try (var jar = new JarFile(args[0])) {
            for (String name : new String[] {"net/minecraft/client/Minecraft",
                    "net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl",
                    "net/minecraft/client/gui/GuiGraphicsExtractor",
                    "net/minecraft/client/gui/components/ChatComponent",
                    "net/minecraft/client/gui/screens/ChatScreen",
                    "net/minecraft/client/gui/components/events/ContainerEventHandler",
                    "net/minecraft/client/resources/language/ClientLanguage",
                    "net/minecraft/network/protocol/common/custom/DiscardedPayload"}) {
                byte[] original;
                try (var input = jar.getInputStream(jar.getJarEntry(name + ".class"))) { original = input.readAllBytes(); }
                byte[] patched = VanillaTransformer.transform(name, original);
                check(!Arrays.equals(original, patched), "Hook missing: " + name);
                var errors = ClassFile.of().verify(patched);
                check(errors.isEmpty(), "Invalid hook: " + errors);
                Class.forName(name.replace('/', '.'), false, ClassLoader.getSystemClassLoader());
            }
        }
        StreamCodec<FriendlyByteBuf, CustomPacketPayload> codec = (StreamCodec<FriendlyByteBuf, CustomPacketPayload>)
                (Object) DiscardedPayload.codec(VanillaPayload.GAL, 32767);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            byte[] frame = GalPacket.reset();
            codec.encode(buffer, new VanillaPayload(VanillaPayload.GAL, frame));
            var decoded = codec.decode(buffer);
            check(decoded instanceof VanillaPayload, "Native DLL did not install payload codec");
            check(Arrays.equals(frame, ((VanillaPayload) decoded).bytes()), "Payload changed");
            buffer.clear().writeZero(GalPacket.MAX_FRAME + 1);
            try { codec.decode(buffer); throw new AssertionError("Oversized frame accepted"); }
            catch (IllegalArgumentException expected) { }
            buffer.clear().writeByte(1);
            var unknown = DiscardedPayload.codec(Identifier.parse("other:untouched"), 32).decode(buffer);
            check(unknown instanceof DiscardedPayload && !buffer.isReadable(), "Vanilla fallback changed");
        } finally { buffer.release(); }
        packetCodecs();
        bridge();
        String version;
        try (var jar = new JarFile(args[0]); var input = jar.getInputStream(jar.getJarEntry("version.json"))) {
            var metadata = new com.google.gson.Gson().fromJson(new java.io.InputStreamReader(input), com.google.gson.JsonObject.class);
            version = metadata.get("id").getAsString();
        }
        if (!"java".equals(System.getProperty("vanillamaster.agent"))) {
            check(NativeOverlay.poll() == null, "Unexpected overlay connection in isolated fixture");
            NativeOverlay.close();
        }
        System.out.println("PASS: game/GUI/image/input/language hooks, verified bytecode, packet codecs/limits/fallback, event/RPC/reset");
    }

    private static void packetCodecs() {
        byte[] frame = GalPacket.reset();
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var sent = new VanillaPayload(VanillaPayload.GAL, frame);
            ServerboundCustomPayloadPacket.STREAM_CODEC.encode(buffer, new ServerboundCustomPayloadPacket(sent));
            var uplink = ServerboundCustomPayloadPacket.STREAM_CODEC.decode(buffer).payload();
            check(uplink instanceof VanillaPayload && Arrays.equals(((VanillaPayload) uplink).bytes(), frame),
                    "Serverbound packet codec changed frame");
            buffer.clear();
            ClientboundCustomPayloadPacket.CONFIG_STREAM_CODEC.encode(buffer, new ClientboundCustomPayloadPacket(sent));
            var downlink = ClientboundCustomPayloadPacket.CONFIG_STREAM_CODEC.decode(buffer).payload();
            check(downlink instanceof VanillaPayload && Arrays.equals(((VanillaPayload) downlink).bytes(), frame),
                    "Clientbound packet codec changed frame");
            buffer.clear();
            var registration = new VanillaPayload(VanillaPayload.REGISTER, GalPacket.CLIENT_CHANNEL.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            ServerboundCustomPayloadPacket.STREAM_CODEC.encode(buffer, new ServerboundCustomPayloadPacket(registration));
            check(ServerboundCustomPayloadPacket.STREAM_CODEC.decode(buffer).payload() instanceof VanillaPayload,
                    "Channel registration codec missing");
            var play = new RegistryFriendlyByteBuf(Unpooled.buffer(), net.minecraft.core.RegistryAccess.EMPTY);
            try {
                ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.encode(play, new ClientboundCustomPayloadPacket(sent));
                var gameplay = ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.decode(play).payload();
                check(gameplay instanceof VanillaPayload && Arrays.equals(((VanillaPayload) gameplay).bytes(), frame),
                        "Gameplay packet codec changed frame");
            } finally { play.release(); }
        } finally { buffer.release(); }
    }

    private static void bridge() {
        Object peer = new Object();
        @SuppressWarnings("unchecked") GalEndpoint<Object>[] pair = new GalEndpoint[2];
        pair[0] = new GalEndpoint<>(true, (p, bytes) -> pair[1].receive(p, bytes), failure -> { throw failure; });
        pair[1] = new GalEndpoint<>(false, (p, bytes) -> pair[0].receive(p, bytes), failure -> { throw failure; });
        var client = new GalEventApi<>(pair[0]);
        VanillaHooks.registerProtocol(pair[0], "26.4.1");
        new VanillaDisplay<>(pair[0], bytes -> {});
        var server = new GalEventApi<>(pair[1]);
        var calls = new AtomicInteger();
        client.listenForEvent("demo", "game", "PlayerReady", (p, data) -> {
            check(data.get("name").equals("Steve"), "Structured event data changed");
            calls.incrementAndGet();
        });
        server.listenForEvent("demo", "game", "Ack", (p, data) -> calls.incrementAndGet());
        server.listenForFunction("demo", "game", "Query", (p, data) -> data);
        pair[0].begin(peer);
        check(new String(pair[1].request(peer, "mastergal:sdk_profile_v1", new byte[0]).join(),
                java.nio.charset.StandardCharsets.US_ASCII).equals("vanilla|26.4.1|" + VanillaMaster.VERSION + "|"),
                "Vanilla SDK profile changed");
        check(pair[1].canSendEvent(peer, "mastergal:program_state_v1")
                && !pair[1].canSendEvent(peer, "mastergal:menu_open"), "Unsupported capabilities advertised");
        check(server.notifyPeer(peer, "demo", "game", "PlayerReady", Map.of("name", "Steve")), "Server event failed");
        check(client.notifyPeer(peer, "demo", "game", "Ack", Map.of()), "Client event failed");
        check(calls.get() == 2, "Event callback count changed");
        check(client.callFunction(peer, "demo", "game", "Query", Map.of("name", "Steve")).join()
                .get("name").equals("Steve"), "RPC failed");
        pair[0].receive(peer, GalPacket.reset());
        check(!client.notifyPeer(peer, "demo", "game", "Ack", Map.of()), "Reset retained capabilities");
        pair[0].begin(peer);
        check(client.notifyPeer(peer, "demo", "game", "Ack", Map.of()), "Reconnect failed");
    }
}
