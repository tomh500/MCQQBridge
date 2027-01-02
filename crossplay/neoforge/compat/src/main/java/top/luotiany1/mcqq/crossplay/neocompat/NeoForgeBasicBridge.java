package top.luotiany1.mcqq.crossplay.neocompat;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.luotiany1.mcqq.crossplay.GalApi;
import top.luotiany1.mcqq.crossplay.GalEventApi;

/** Communication-only client adapter. Initialize once from the owning mod constructor. */
public final class NeoForgeBasicBridge {
    private static final Logger LOG = LoggerFactory.getLogger(NeoForgeBasicBridge.class);
    private static final long HELLO_INTERVAL = TimeUnit.SECONDS.toNanos(2);
    private static NeoForgeBasicBridge instance;
    private final GalEndpoint<Minecraft> gal = new GalEndpoint<>(true, NeoForgeBasicBridge::send,
            failure -> LOG.warn("MasterGAL compatibility handler failed", failure));
    private final GalEventApi<Minecraft> events = new GalEventApi<>(gal);
    private final List<Consumer<Minecraft>> closed = new ArrayList<>();
    private ClientPacketListener connection;
    private boolean available;
    private long lastHello;

    public NeoForgeBasicBridge(IEventBus modBus) {
        Objects.requireNonNull(modBus);
        if (instance != null) throw new IllegalStateException("NeoForge compatibility bridge already initialized");
        BasicProfile.install(gal, () -> SharedConstants.getCurrentVersion().id(),
                () -> ModList.get().getModContainerById("neoforge")
                    .map(mod -> mod.getModInfo().getVersion().toString()).orElse("unknown"),
                (client, text) -> client.gui.getChat().addMessage(Component.literal(text)));
        modBus.addListener(NeoForgeBasicBridge::registerPayload);
        modBus.addListener(NeoForgeBasicBridge::registerClientHandler);
        NeoForge.EVENT_BUS.addListener(this::tick);
        gal.onReady(client -> LOG.info("MasterGAL communication-only session ready"));
        instance = this;
    }

    public static void initialize(IEventBus modBus) { new NeoForgeBasicBridge(modBus); }
    public static GalApi<Minecraft> api() { return requireInstance().gal; }
    public static GalEventApi<Minecraft> events() { return requireInstance().events; }
    public static void onSessionClosed(Consumer<Minecraft> listener) {
        requireInstance().closed.add(Objects.requireNonNull(listener));
    }
    private static NeoForgeBasicBridge requireInstance() {
        if (instance == null) throw new IllegalStateException("NeoForge compatibility bridge is not initialized");
        return instance;
    }

    static void registerPayload(RegisterPayloadHandlersEvent event) {
        // Bukkit plugin messages contain the GAL frame without a codec length prefix.
        event.registrar("1").optional().playBidirectional(GalPayload.TYPE, GalPayload.CODEC,
                (payload, context) -> {});
    }
    static void registerClientHandler(RegisterClientPayloadHandlersEvent event) {
        event.register(GalPayload.TYPE, (payload, context) -> context.enqueueWork(() -> {
            Minecraft client = Minecraft.getInstance();
            ClientPacketListener active = client.getConnection();
            if (active == null || active.getConnection() != context.connection()) return;
            NeoForgeBasicBridge bridge = requireInstance();
            bridge.selectConnection(client, active);
            GalPacket frame = GalPacket.decode(payload.bytes());
            if (frame != null && frame.kind == GalPacket.Kind.RESET) bridge.closeSession(client);
            else if (frame != null) bridge.gal.receive(client, payload.bytes());
        }));
    }
    private void tick(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        ClientPacketListener active = client.getConnection();
        if (active != null && !active.getConnection().isConnected()) active = null;
        selectConnection(client, active);
        boolean advertised = active != null && NetworkRegistry.hasChannel(active, GalPayload.TYPE.id());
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
    private static void send(Minecraft client, byte[] bytes) {
        if (!client.isSameThread()) throw new IllegalStateException("GAL API must be called on the client game thread");
        ClientPacketListener active = client.getConnection();
        if (active != null && NetworkRegistry.hasChannel(active, GalPayload.TYPE.id()))
            active.send(new ServerboundCustomPayloadPacket(new GalPayload(bytes)));
    }

    record GalPayload(byte[] bytes) implements CustomPacketPayload {
        static final Type<GalPayload> TYPE = new Type<>(Identifier.parse(GalPacket.CLIENT_CHANNEL));
        static final StreamCodec<FriendlyByteBuf, GalPayload> CODEC = CustomPacketPayload.codec(
            (payload, buffer) -> {
                if (payload.bytes.length > GalPacket.MAX_FRAME) throw new IllegalArgumentException("GAL frame too large");
                buffer.writeBytes(payload.bytes);
            }, buffer -> {
                if (buffer.readableBytes() > GalPacket.MAX_FRAME) throw new DecoderException("GAL frame too large");
                byte[] bytes = new byte[buffer.readableBytes()];
                buffer.readBytes(bytes);
                return new GalPayload(bytes);
            });
        @Override public Type<GalPayload> type() { return TYPE; }
    }
}
