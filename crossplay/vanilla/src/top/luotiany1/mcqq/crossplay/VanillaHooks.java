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
    private static final VanillaDisplay<Minecraft> DISPLAY = new VanillaDisplay<>(API, NativeOverlay::send);
    private static ClientPacketListener session;
    private static boolean initialized;
    private static boolean registering;
    private static boolean enabled;
    private static long nextHello;

    static GalEventApi<Minecraft> events() { return EVENTS; }
    static GalApi<Minecraft> api() { return API; }
    static void requireRegistration() {
        if (!registering || !Minecraft.getInstance().isSameThread())
            throw new IllegalStateException("Register handlers in the local VanillaMaster entrypoint");
    }

    private static void initialize() {
        initialized = true;
        String version = SharedConstants.getCurrentVersion().id();
        if (!Set.of("26.2", "26.3", "26.4", "26.4.1").contains(version)) {
            LOG.log(System.Logger.Level.ERROR, "Unsupported Minecraft version: " + version);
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
            if (!entrypoint.isBlank()) {
                Class<?> type = Class.forName(entrypoint, true, ClassLoader.getSystemClassLoader());
                type.getMethod("initialize").invoke(null);
            }
            enabled = true;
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
    }

    public static void tick() {
        if (!Boolean.getBoolean("vanillamaster.native.ready")) {
            if (enabled) {
                enabled = false;
                API.close(Minecraft.getInstance());
                DISPLAY.reset();
                NativeOverlay.close();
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
            DISPLAY.reset();
            NativeOverlay.close();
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
        for (int count = 0; count < 8; ++count) {
            byte[] response = NativeOverlay.poll();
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
    }

    public static String translation(String key) {
        return null;
    }

    public static void close() {
        DISPLAY.reset();
        NativeOverlay.close();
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
                NativeOverlay.close();
                API.close(client);
                nextHello = 0;
            } else API.receive(client, payload.bytes());
        });
        return true;
    }
}
