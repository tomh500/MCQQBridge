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
    private static ClientPacketListener session;
    private static boolean initialized;
    private static boolean registering;
    private static boolean enabled;
    private static long nextHello;
    private static VanillaVoiceAdapter voice;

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
        API.onRequest("mastergal:client_info", (client, payload) -> version.getBytes(StandardCharsets.UTF_8));
        String entrypoint = System.getProperty("vanillamaster.entrypoint", "");
        registering = true;
        try {
            if (Boolean.getBoolean("vanillamaster.voice")) {
                String adapter = version.replace('.', '_');
                voice = (VanillaVoiceAdapter) Class.forName("top.luotiany1.galvoice.VanillaVoice" + adapter)
                        .getConstructor().newInstance();
                voice.initialize(API);
            }
            if (!entrypoint.isBlank()) {
                Class<?> type = Class.forName(entrypoint, true, ClassLoader.getSystemClassLoader());
                type.getMethod("initialize").invoke(null);
            }
            enabled = true;
            System.setProperty("vanillamaster.version", VanillaMaster.VERSION);
            System.setProperty("vanillamaster.mods", voice == null ? "" : "galvoice");
            System.setProperty("vanillamaster.status", "ready");
            LOG.log(System.Logger.Level.INFO, "VanillaMaster " + VanillaMaster.VERSION + " ready on " + version);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (voice != null) { voice.close(); voice = null; }
            System.setProperty("vanillamaster.status", "failed:client initialization");
            LOG.log(System.Logger.Level.ERROR, "Local entrypoint failed; event bridge disabled", failure);
        } finally { registering = false; }
    }

    public static void tick() {
        if (!Boolean.getBoolean("vanillamaster.native.ready")) {
            if (enabled) {
                enabled = false;
                API.close(Minecraft.getInstance());
                if (voice != null) voice.reset();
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
        if (voice != null) {
            if (session != null && session.getCommands().getRoot().getChild("galvoice") == null) {
                session.getCommands().register(com.mojang.brigadier.builder.LiteralArgumentBuilder
                        .<net.minecraft.client.multiplayer.ClientSuggestionProvider>literal("galvoice").executes(context -> {
                            voice.requestSettings();
                            return 1;
                        }));
            }
            voice.tick(client);
        }
    }

    public static boolean command(String command) {
        if (!enabled || voice == null || !command.equals("galvoice")) return false;
        voice.requestSettings();
        return true;
    }

    public static void draw(Object graphics) {
        if (enabled && voice != null) voice.draw((net.minecraft.client.gui.GuiGraphicsExtractor) graphics);
    }

    public static String translation(String key) {
        return enabled && voice != null ? VanillaVoiceSupport.translation(key) : null;
    }

    public static void close() {
        if (voice != null) voice.close();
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
                API.close(client);
                nextHello = 0;
            } else API.receive(client, payload.bytes());
        });
        return true;
    }
}
