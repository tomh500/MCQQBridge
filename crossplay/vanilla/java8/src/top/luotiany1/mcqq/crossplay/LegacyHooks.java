package top.luotiany1.mcqq.crossplay;

import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CPacketCustomPayload;
import net.minecraft.network.play.server.SPacketCustomPayload;

/** All API state and UI are owned by the Minecraft thread, including queued packet delivery. */
public final class LegacyHooks {
    private static final GalEndpoint<Minecraft> API = new GalEndpoint<>(true, LegacyHooks::send,
            error -> System.err.println("[VanillaMaster] Legacy event handler failed: " + error.getClass().getSimpleName()));
    private static final GalEventApi<Minecraft> EVENTS = new GalEventApi<>(API);
    private static final VanillaDisplay<Minecraft> DISPLAY = new VanillaDisplay<>(API, LegacyOverlay::send);
    private static NetHandlerPlayClient session;
    private static boolean initialized, enabled, registering;
    private static long nextHello;
    private static net.minecraft.client.settings.KeyBinding modulesKey;
    static GalApi<Minecraft> api() { return API; }
    static GalEventApi<Minecraft> events() { return EVENTS; }
    static void requireRegistration() {
        if (!registering || !Minecraft.getMinecraft().isCallingFromMinecraftThread()) throw new IllegalStateException("Register in the local entrypoint");
    }
    private static void initialize(Minecraft client) throws ReflectiveOperationException {
        initialized = true;
        if (!"1.12.2".equals(System.getProperty("vanillamaster.game.version"))) throw new UnsupportedOperationException("Unverified Minecraft client");
        registerProtocol(API);
        API.onEvent("galclient:overlay_v1", (peer, bytes) -> DISPLAY.raw(bytes));
        API.onReady(peer -> {
            if (peer.getCurrentServerData() != null) DISPLAY.begin(peer, peer.getCurrentServerData().serverIP,
                    peer.mcDataDir.toPath().resolve("config/mastergal-display.properties"));
        });
        registering = true;
        try {
            modulesKey=new net.minecraft.client.settings.KeyBinding("VanillaMaster 模块列表",org.lwjgl.input.Keyboard.KEY_F8,"VanillaMaster");
            modulesKey.setKeyCode(LegacyKeyOptions.savedCode(client.mcDataDir.toPath().resolve("options.txt"),
                    modulesKey.getKeyDescription(),modulesKey.getKeyCode()));
            net.minecraft.client.settings.KeyBinding[] keys=java.util.Arrays.copyOf(client.gameSettings.keyBindings,client.gameSettings.keyBindings.length+1);
            keys[keys.length-1]=modulesKey; client.gameSettings.keyBindings=keys;
            net.minecraft.client.settings.KeyBinding.resetKeyBindingArrayAndHash();
            try { LegacyVoice.initialize(API); }
            catch (Exception | LinkageError unavailable) { System.err.println("[VanillaMaster] Voice module unavailable: " + unavailable.getClass().getSimpleName()); }
            try {
                VanillaImageCodec.initialize();
                top.luotiany1.mcqq.crossplay.images.VanillaImageAdapter.initialize();
                VanillaModules.installed("mcqq-images","1.2.5","jni-java");
            } catch(Exception | LinkageError unavailable) { System.err.println("[VanillaMaster] Image module unavailable: " + unavailable.getClass().getSimpleName()); }
            try { LegacyRawInput.initialize(); }
            catch(Exception | LinkageError unavailable) { System.err.println("[VanillaMaster] Raw Input module unavailable: " + unavailable.getClass().getSimpleName()); }
            String entrypoint = System.getProperty("vanillamaster.entrypoint", "");
            if (!entrypoint.trim().isEmpty()) Class.forName(entrypoint, true, ClassLoader.getSystemClassLoader())
                    .getMethod("initialize").invoke(null);
            enabled = true;
            System.setProperty("vanillamaster.version", LegacyAgent.VERSION);
            System.setProperty("vanillamaster.mods", "");
            System.setProperty("vanillamaster.status", "ready");
        } finally { registering = false; }
    }
    static <P> void registerProtocol(GalApi<P> api) {
        api.onRequest("mastergal:client_info", (peer, payload) -> "1.12.2".getBytes(StandardCharsets.UTF_8));
        api.onRequest("mastergal:sdk_profile_v1", (peer, payload) -> payload.length == 0
                ? ("vanilla|1.12.2|" + LegacyAgent.VERSION + "|").getBytes(StandardCharsets.US_ASCII) : null);
        api.onRequest("mastergal:modules_v1", (peer, payload) -> payload.length == 0 ? VanillaModules.json().getBytes(StandardCharsets.US_ASCII) : null);
    }
    public static void tick() {
        if (!Boolean.getBoolean("vanillamaster.native.ready")) { if (enabled) close(); return; }
        Minecraft client = Minecraft.getMinecraft();
        try {
            if (!initialized) initialize(client);
            if (!enabled) return;
            NetHandlerPlayClient current = client.getConnection();
            if (current != null && (client.player == null || !current.getNetworkManager().isChannelOpen()
                    || current.getNetworkManager().getNetHandler() != current)) current = null;
            if (session != current) {
                reset(client); session = current;
                if (current != null) current.sendPacket(new CPacketCustomPayload("REGISTER", new PacketBuffer(
                        Unpooled.wrappedBuffer(GalPacket.CLIENT_CHANNEL.getBytes(StandardCharsets.UTF_8)))));
            }
            long now = System.nanoTime();
            if (session != null && !API.isReady(client) && (nextHello == 0 || now - nextHello >= 0)) {
                nextHello = now + TimeUnit.SECONDS.toNanos(2); API.begin(client);
            }
            API.expire(); LegacyOverlay.tick(); LegacyVoice.tick(); top.luotiany1.mcqq.crossplay.images.VanillaImageAdapter.tick();
            LegacyRawInput.tick();
            if(modulesKey.isPressed() && !(client.currentScreen instanceof LegacyModuleScreen)) client.displayGuiScreen(new LegacyModuleScreen(client.currentScreen));
            for (int count = 0; count < 8; count++) {
                byte[] response = LegacyOverlay.poll(); if (response == null) break;
                if (!DISPLAY.reply(response) && session != null && API.canSendEvent(client, "galclient:overlay_result_v1"))
                    API.sendEvent(client, "galclient:overlay_result_v1", response);
            }
            if (session != null && API.isReady(client)) DISPLAY.tick();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            enabled = false; System.setProperty("vanillamaster.status", "failed:1.12.2 client initialization");
            LegacyVoice.close(); LegacyRawInput.close();
            LegacyOverlay.close(); API.close(client);
            System.err.println("[VanillaMaster] Legacy adapter disabled: " + failure.getClass().getSimpleName());
        }
    }
    private static void reset(Minecraft client) { DISPLAY.reset(); LegacyOverlay.close(); LegacyVoice.reset(); API.close(client); nextHello = 0; }
    public static void close() { reset(Minecraft.getMinecraft()); LegacyVoice.close(); LegacyRawInput.close(); session = null; enabled = false; }
    public static void draw() { if (enabled) { LegacyOverlay.draw(); LegacyVoice.draw(); top.luotiany1.mcqq.crossplay.images.VanillaImageAdapter.draw(); } }
    static void openDisplay() { LegacyOverlay.open(); }
    static void openModules() { Minecraft client=Minecraft.getMinecraft(); client.displayGuiScreen(new LegacyModuleScreen(client.currentScreen)); }
    private static void send(Minecraft client, byte[] bytes) {
        if (session == null || client.getConnection() != session) throw new IllegalStateException("No active play connection");
        session.sendPacket(new CPacketCustomPayload(GalPacket.CLIENT_CHANNEL, new PacketBuffer(Unpooled.wrappedBuffer(bytes))));
    }
    public static boolean receive(Object listener, Object packet) {
        SPacketCustomPayload incoming = (SPacketCustomPayload)packet;
        if (!GalPacket.CLIENT_CHANNEL.equals(incoming.getChannelName())) return false;
        final byte[] bytes = copyPayload(incoming);
        if (bytes == null) return true;
        NetHandlerPlayClient source = (NetHandlerPlayClient)listener;
        Minecraft client = Minecraft.getMinecraft();
        client.addScheduledTask(() -> {
            if (!enabled || source != session || source != client.getConnection()) return;
            if (Arrays.equals(bytes, GalPacket.reset())) reset(client); else API.receive(client, bytes);
        });
        return true;
    }
    static byte[] copyPayload(SPacketCustomPayload incoming) {
        PacketBuffer buffer = incoming.getBufferData();
        try {
            if (buffer.readableBytes() > GalPacket.MAX_FRAME) return null;
            byte[] bytes = new byte[buffer.readableBytes()]; buffer.getBytes(buffer.readerIndex(), bytes); return bytes;
        } finally { buffer.release(); }
    }
}
