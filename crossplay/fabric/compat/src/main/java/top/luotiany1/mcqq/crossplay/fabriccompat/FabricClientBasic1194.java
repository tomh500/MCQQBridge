package top.luotiany1.mcqq.crossplay.fabriccompat;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.luotiany1.mcqq.crossplay.GalApi;
import top.luotiany1.mcqq.crossplay.GalEventApi;

/** Raw-channel GAL client for Minecraft 1.19.4; no content or rendering registration. */
public final class FabricClientBasic1194 implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger(FabricClientBasic1194.class);
    static final ResourceLocation CHANNEL = new ResourceLocation(GalPacket.CLIENT_CHANNEL);
    private static final long HELLO_INTERVAL = TimeUnit.SECONDS.toNanos(2);
    private static FabricClientBasic1194 instance;
    private final GalEndpoint<Minecraft> gal = new GalEndpoint<>(true, FabricClientBasic1194::send,
            failure -> LOG.warn("MasterGAL compatibility handler failed", failure));
    private final GalEventApi<Minecraft> events = new GalEventApi<>(gal);
    private final List<Consumer<Minecraft>> closed = new ArrayList<>();
    private ClientPacketListener connection;
    private boolean available;
    private long lastHello;

    public static void initialize() { new FabricClientBasic1194().onInitializeClient(); }
    @Override public void onInitializeClient() {
        if (instance != null) throw new IllegalStateException("Fabric 1.19.4 compatibility bridge already initialized");
        BasicProfile.install(gal, () -> version("minecraft"), () -> version("fabricloader"),
                (client, text) -> client.gui.getChat().addMessage(Component.literal(text)));
        registerTransport();
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            if (client.getConnection() == handler) selectConnection(client, handler);
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            if (connection == handler) selectConnection(client, null);
        }));
        gal.onReady(client -> LOG.info("MasterGAL communication-only session ready"));
        instance = this;
    }
    private static String version(String mod) {
        return FabricLoader.getInstance().getModContainer(mod)
                .map(container -> container.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
    }
    public static GalApi<Minecraft> api() { return requireInstance().gal; }
    public static Object peer() { return Minecraft.getInstance(); }
    public static GalEventApi<Minecraft> events() { return requireInstance().events; }
    public static void onSessionClosed(Consumer<Minecraft> listener) {
        requireInstance().closed.add(Objects.requireNonNull(listener));
    }
    private static FabricClientBasic1194 requireInstance() {
        if (instance == null) throw new IllegalStateException("Fabric compatibility bridge is not initialized");
        return instance;
    }
    static void registerTransport() {
        boolean registered = ClientPlayNetworking.registerGlobalReceiver(CHANNEL, (client, handler, buffer, sender) -> {
            byte[] bytes = readPayload(buffer);
            client.execute(() -> {
                if (client.getConnection() != handler || !handler.getConnection().isConnected()) return;
                FabricClientBasic1194 bridge = requireInstance();
                bridge.selectConnection(client, handler);
                GalPacket packet = GalPacket.decode(bytes);
                if (packet != null && packet.kind == GalPacket.Kind.RESET) bridge.closeSession(client);
                else if (packet != null) bridge.gal.receive(client, bytes);
            });
        });
        if (!registered) throw new IllegalStateException("mcqq:gal already has a Fabric client receiver");
    }
    static byte[] readPayload(FriendlyByteBuf buffer) {
        int size = buffer.readableBytes();
        if (size > GalPacket.MAX_FRAME) throw new DecoderException("GAL frame too large");
        byte[] bytes = new byte[size];
        buffer.readBytes(bytes);
        return bytes;
    }
    static FriendlyByteBuf writePayload(byte[] bytes) {
        if (bytes.length > GalPacket.MAX_FRAME) throw new IllegalArgumentException("GAL frame too large");
        // Raw custom payload framing: Bukkit has already delimited the plugin message.
        return new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
    }
    private static void send(Minecraft client, byte[] bytes) {
        if (!client.isSameThread()) throw new IllegalStateException("GAL API must be called on the client game thread");
        if (client.getConnection() != null && ClientPlayNetworking.canSend(CHANNEL))
            ClientPlayNetworking.send(CHANNEL, writePayload(bytes));
    }
    private void tick(Minecraft client) {
        ClientPacketListener active = client.getConnection();
        if (active != null && !active.getConnection().isConnected()) active = null;
        selectConnection(client, active);
        boolean advertised = active != null && ClientPlayNetworking.canSend(CHANNEL);
        if (available && !advertised) closeSession(client);
        available = advertised;
        long now = System.nanoTime();
        if (available && !gal.isReady(client) && (lastHello == 0 || now - lastHello >= HELLO_INTERVAL)) {
            lastHello = now;
            gal.begin(client);
        }
        gal.expire();
    }
    private void selectConnection(Minecraft client, ClientPacketListener active) {
        if (connection != active) {
            closeSession(client);
            connection = active;
            available = false;
        }
    }
    private void closeSession(Minecraft client) {
        boolean ready = gal.isReady(client);
        lastHello = 0;
        gal.close(client);
        if (ready) for (Consumer<Minecraft> listener : List.copyOf(closed)) {
            try { listener.accept(client); }
            catch (RuntimeException failure) { LOG.warn("MasterGAL session listener failed", failure); }
        }
    }
}
