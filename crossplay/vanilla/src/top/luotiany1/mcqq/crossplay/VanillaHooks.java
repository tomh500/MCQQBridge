package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.resources.Identifier;

public final class VanillaHooks {
    private static final System.Logger LOG = System.getLogger("VanillaMaster");
    private static final GalEndpoint<Minecraft> API = new GalEndpoint<>(true,
            (client, bytes) -> send(client, new VanillaPayload(VanillaPayload.GAL, bytes)),
            failure -> LOG.log(System.Logger.Level.WARNING, "Event handler failed", failure));
    private static final GalEventApi<Minecraft> EVENTS = new GalEventApi<>(API);
    private static final boolean CPP_UI = "cpp".equals(System.getProperty("vanillamaster.ui", "java"));
    private static final VanillaDisplay<Minecraft> DISPLAY = new VanillaDisplay<>(API, VanillaHooks::display);
    private static ClientPacketListener session;
    private static boolean initialized;
    private static boolean registering;
    private static boolean enabled;
    private static long nextHello;
    private static VanillaVoiceAdapter voice;
    private static net.minecraft.client.KeyMapping modulesKey;

    static GalEventApi<Minecraft> events() { return EVENTS; }
    static GalApi<Minecraft> api() { return API; }
    static void requireRegistration() {
        if (!registering || !Minecraft.getInstance().isSameThread())
            throw new IllegalStateException("Register handlers in the local VanillaMaster entrypoint");
    }

    private static void initialize() {
        initialized = true;
        String version = SharedConstants.getCurrentVersion().id();
        if (!modernVersion(version)) {
            LOG.log(System.Logger.Level.ERROR, "Unsupported Minecraft version: " + version);
            System.setProperty("vanillamaster.status", "failed:unsupported Minecraft version");
            return;
        }
        registerProtocol(API, version);
        API.onEvent("galclient:overlay_v1", (client, bytes) -> DISPLAY.raw(bytes));
        API.onReady(client -> {
            if (client.getCurrentServer() != null) DISPLAY.begin(client, client.getCurrentServer().ip,
                    client.gameDirectory.toPath().resolve("config/mastergal-display.properties"));
        });
        String entrypoint = System.getProperty("vanillamaster.entrypoint", "");
        registering = true;
        try {
            modulesKey = VanillaVoiceSupport.register(new net.minecraft.client.KeyMapping("key.vanillamaster.modules",
                    NativeVoiceBindings.inputConstant("KEY_F8"), net.minecraft.client.KeyMapping.Category.register(Identifier.parse("mastergal:modules"))));
            try {
                VanillaNativeModules.load("GalVoice-0.3.4.dll");
                var module = new NativeVoiceClient();
                module.initialize(API);
                voice = module;
                VanillaModules.installed("galvoice", "0.3.4", "jni");
                System.setProperty("vanillamaster.voice", "true");
            } catch (Exception | LinkageError unavailable) {
                System.setProperty("vanillamaster.voice", "false");
                LOG.log(System.Logger.Level.WARNING, "Voice module unavailable", unavailable);
            }
            try { VanillaImages.initialize(); }
            catch (Exception | LinkageError unavailable) { LOG.log(System.Logger.Level.WARNING, "Image module unavailable", unavailable); }
            if (!entrypoint.isBlank()) {
                Class<?> type = Class.forName(entrypoint, true, ClassLoader.getSystemClassLoader());
                type.getMethod("initialize").invoke(null);
            }
            enabled = true;
            if (!"java".equals(System.getProperty("vanillamaster.agent"))) VanillaModules.agentInstalled("jvmti-bridge", VanillaMaster.VERSION);
            System.setProperty("vanillamaster.version", VanillaMaster.VERSION);
            System.setProperty("vanillamaster.mods", "");
            System.setProperty("vanillamaster.status", "ready");
            LOG.log(System.Logger.Level.INFO, "VanillaMaster " + VanillaMaster.VERSION + " ready on " + version);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            System.setProperty("vanillamaster.status", "failed:client initialization");
            LOG.log(System.Logger.Level.ERROR, "Local entrypoint failed; event bridge disabled", failure);
        } finally { registering = false; }
    }

    static <P> void registerProtocol(GalApi<P> api, String version) {
        api.onRequest("mastergal:client_info", (client, payload) -> version.getBytes(StandardCharsets.UTF_8));
        api.onRequest("mastergal:sdk_profile_v1", (client, payload) -> payload.length == 0
                ? ("vanilla|" + version + "|" + VanillaMaster.VERSION + "|").getBytes(StandardCharsets.US_ASCII) : null);
        api.onRequest("mastergal:modules_v1", (client, payload) -> payload.length == 0
                ? VanillaModules.json().getBytes(StandardCharsets.US_ASCII) : null);
    }

    public static void tick() {
        if (!Boolean.getBoolean("vanillamaster.native.ready")) {
            if (enabled) {
                enabled = false;
                if (voice != null) { voice.close(); voice=null; VanillaModules.uninstalled("galvoice"); }
                VanillaImages.reset();
                API.close(Minecraft.getInstance());
                DISPLAY.reset();
                closeDisplay();
            }
            return;
        }
        if (!initialized) initialize();
        if (!enabled) return;
        Minecraft client = Minecraft.getInstance();
        ClientPacketListener current = client.getConnection();
        boolean playing = current != null && client.player != null
                && current.getConnection().getPacketListener() == current;
        if (!playing) current = null;
        if (session != current) {
            if (voice != null) voice.reset();
            VanillaImages.reset();
            DISPLAY.reset();
            closeDisplay();
            API.close(client);
            session = current;
            nextHello = 0;
            if (current != null) send(client, new VanillaPayload(VanillaPayload.REGISTER,
                    GalPacket.CLIENT_CHANNEL.getBytes(StandardCharsets.UTF_8)));
        }
        long now = System.nanoTime();
        if (session != null && !API.isReady(client) && (nextHello == 0 || now - nextHello >= 0)) {
            nextHello = now + TimeUnit.SECONDS.toNanos(2);
            API.begin(client);
        }
        API.expire();
        if (modulesKey.consumeClick() && !(client.gui.screen() instanceof VanillaModuleScreen)) openModules();
        if (voice != null) voice.tick(client);
        if (!CPP_UI) JavaOverlay.tick();
        for (int count = 0; count < 8; ++count) {
            byte[] response = CPP_UI ? NativeOverlay.poll() : JavaOverlay.poll();
            if (response == null) break;
            if (DISPLAY.reply(response)) continue;
            if (session != null && API.canSendEvent(client, "galclient:overlay_result_v1"))
                API.sendEvent(client, "galclient:overlay_result_v1", response);
        }
        if (session != null && API.isReady(client)) DISPLAY.tick();
    }

    public static boolean command(String command) {
        return false;
    }

    public static void draw(Object graphics) {
        if (enabled && voice != null) voice.draw((net.minecraft.client.gui.GuiGraphicsExtractor) graphics);
        if (enabled && !CPP_UI) JavaOverlay.draw(graphics);
    }

    public static String translation(String key) {
        if (key.equals("key.vanillamaster.modules")) return "VanillaMaster 模块列表";
        if (key.equals("key.category.mastergal.modules") || key.equals("key.categories.mastergal.modules")) return "VanillaMaster";
        return VanillaVoiceSupport.translation(key);
    }

    public static void close() {
        if (voice != null) voice.close();
        VanillaImages.reset();
        DISPLAY.reset();
        closeDisplay();
    }

    private static void send(Minecraft client, VanillaPayload payload) {
        if (session == null || client.getConnection() != session)
            throw new IllegalStateException("No active VanillaMaster play connection");
        session.send(new ServerboundCustomPayloadPacket(payload));
    }

    public static Object codec(Object id, int maximum) {
        return id.equals(VanillaPayload.GAL) || id.equals(VanillaPayload.REGISTER)
                ? VanillaPayload.codec((Identifier) id, maximum) : null;
    }

    public static boolean receive(Object listener, Object packet) {
        var incoming = (ClientboundCustomPayloadPacket) packet;
        if (!(incoming.payload() instanceof VanillaPayload payload)) return false;
        if (!payload.id().equals(VanillaPayload.GAL)) return true;
        var source = (ClientCommonPacketListenerImpl) listener;
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            // A queued packet from a previous backend must not negotiate the next session.
            if (!enabled || source != session || source != client.getConnection()) return;
            if (Arrays.equals(payload.bytes(), GalPacket.reset())) {
                DISPLAY.reset();
                closeDisplay();
                API.close(client);
                nextHello = 0;
            } else API.receive(client, payload.bytes());
        });
        return true;
    }

    private static void display(byte[] bytes) {
        if (CPP_UI) {
            var model = com.google.gson.JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            model.addProperty("interactive", true);
            NativeOverlay.send(model.toString().getBytes(StandardCharsets.UTF_8));
        } else JavaOverlay.send(bytes);
    }
    private static void closeDisplay() {
        if (CPP_UI) NativeOverlay.close(); else JavaOverlay.close();
    }
    static void openDisplay() { if (!CPP_UI) JavaOverlay.open(); }
    static void openModules() { var client=Minecraft.getInstance(); client.gui.setScreen(new VanillaModuleScreen(client.gui.screen())); }
    static boolean modernVersion(String version) {
        return VanillaLauncher.modernVersion(version);
    }
}
