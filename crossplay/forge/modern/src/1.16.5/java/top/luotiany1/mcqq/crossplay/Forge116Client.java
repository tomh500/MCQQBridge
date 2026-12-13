package top.luotiany1.mcqq.crossplay;

import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelPipeline;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CCustomPayloadPacket;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.StringTextComponent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.network.FMLNetworkConstants;
import net.minecraftforge.fml.network.NetworkDirection;
import net.minecraftforge.fml.network.NetworkEvent;
import net.minecraftforge.fml.network.NetworkHooks;
import net.minecraftforge.fml.network.NetworkInstance;
import net.minecraftforge.fml.network.NetworkRegistry;
import net.minecraftforge.fml.network.event.EventNetworkChannel;
import net.minecraftforge.network.VanillaConnectionNetworkFilter;
import net.minecraftforge.versions.mcp.MCPVersion;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Forge 36 play channel and vanilla plugin messaging for Minecraft 1.16.5. */
final class Forge116Client implements ForgeClient {
    private static final Logger LOG = LogManager.getLogger("ForgeMaster");
    private static final ResourceLocation CHANNEL = new ResourceLocation(GalPacket.CLIENT_CHANNEL);
    private static final long HELLO_INTERVAL = TimeUnit.SECONDS.toNanos(2);

    private final GalEndpoint<Minecraft> gal = new GalEndpoint<>(true, (client, bytes) -> {
        if (this.connection != null && this.connection.isConnected()) {
            this.connection.send(new CCustomPayloadPacket(CHANNEL,
                    new PacketBuffer(Unpooled.wrappedBuffer(bytes))));
        }
    }, failure -> LOG.warn("MasterGAL handler failed", failure));
    private final GalEventApi<Minecraft> events = new GalEventApi<>(gal);
    private final List<Consumer<Minecraft>> sessionClosed = new ArrayList<>();
    private EventNetworkChannel transport;
    private NetworkManager connection;
    private boolean vanillaAdvertised;
    private long lastHello;

    @Override
    public GalApi<Minecraft> api() {
        return gal;
    }

    @Override
    public GalEventApi<Minecraft> events() {
        return events;
    }

    @Override
    public void onSessionClosed(Consumer<Minecraft> listener) {
        sessionClosed.add(Objects.requireNonNull(listener));
    }

    @Override
    public void start() {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        transport = NetworkRegistry.newEventChannel(CHANNEL, () -> "1", remote -> true, remote -> true);
        transport.addListener(this::receive);
        observeVanillaRegistrations();
        gal.onRequest("mastergal:client_info", (client, bytes) ->
                MCPVersion.getMCVersion().getBytes(StandardCharsets.UTF_8));
        gal.onEvent("mastergal:notice", (client, bytes) -> {
            if (client.player != null) {
                client.player.displayClientMessage(new StringTextComponent(
                        "收到 Spigot 事件，当前世界：" + new String(bytes, StandardCharsets.UTF_8)), false);
            }
        });
        MinecraftForge.EVENT_BUS.addListener(Forge116Client::beforeRegistryResend);
        MinecraftForge.EVENT_BUS.addListener(this::tick);
    }

    private static void beforeRegistryResend(ClientPlayerNetworkEvent.LoggedInEvent event) {
        NetworkManager active = event.getNetworkManager();
        if (active == null || !NetworkHooks.isVanillaConnection(active)) {
            return;
        }
        // A proxy can send Join Game again on the same connection. Forge reinjects its
        // filter after LoggedInEvent, so remove the previous Forge instance before it does.
        ChannelPipeline pipeline = active.channel().pipeline();
        ChannelHandler filter = pipeline.get("forge:vanilla_filter");
        if (filter != null && filter.getClass() == VanillaConnectionNetworkFilter.class) {
            pipeline.remove(filter);
        }
    }

    private void observeVanillaRegistrations() {
        // Forge 36's isRemotePresent only consults FML negotiation, excluding Bukkit advertisements.
        // Attach to Forge's existing registration channels and keep their payload handling intact.
        FMLNetworkConstants.init();
        try {
            Method findTarget = NetworkRegistry.class.getDeclaredMethod("findTarget", ResourceLocation.class);
            findTarget.setAccessible(true);
            observeRegistration(findTarget, "register", true);
            observeRegistration(findTarget, "unregister", false);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("ForgeMaster could not observe Forge 36 channel advertisements", failure);
        }
    }

    private void observeRegistration(Method findTarget, String name, boolean adding)
            throws ReflectiveOperationException {
        Optional<?> target = (Optional<?>) findTarget.invoke(null, new ResourceLocation("minecraft", name));
        NetworkInstance instance = (NetworkInstance) target.orElseThrow(
                () -> new IllegalStateException("Missing Forge 36 channel: minecraft:" + name));
        instance.addListener((NetworkEvent.ServerCustomPayloadEvent event) -> {
            PacketBuffer buffer = event.getPayload();
            // Forge's own listener may already have moved the reader index to the end.
            if (buffer == null || buffer.writerIndex() > 32767) {
                return;
            }
            String channels = buffer.toString(0, buffer.writerIndex(), StandardCharsets.UTF_8);
            for (String channel : channels.split(String.valueOf((char) 0))) {
                if (GalPacket.CLIENT_CHANNEL.equals(channel)) {
                    Minecraft client = Minecraft.getInstance();
                    NetworkManager source = event.getSource().get().getNetworkManager();
                    client.execute(() -> registrationChanged(client, source, adding));
                    return;
                }
            }
        });
    }

    private void registrationChanged(Minecraft client, NetworkManager source, boolean adding) {
        if (!source.isConnected() || (connection != null && source != connection && connection.isConnected())) {
            return;
        }
        selectConnection(client, source);
        vanillaAdvertised = adding;
        if (!adding) {
            closeSession(client);
        }
    }

    private boolean hasChannel(NetworkManager active) {
        return vanillaAdvertised || transport.isRemotePresent(active);
    }

    private void selectConnection(Minecraft client, NetworkManager active) {
        if (connection != active) {
            connection = active;
            vanillaAdvertised = false;
            closeSession(client);
        }
    }

    private void receive(NetworkEvent event) {
        NetworkEvent.Context context = event.getSource().get();
        PacketBuffer buffer = event.getPayload();
        if (context.getDirection() != NetworkDirection.PLAY_TO_CLIENT || buffer == null) {
            return;
        }
        context.setPacketHandled(true);
        if (buffer.readableBytes() > GalPacket.MAX_FRAME) {
            return;
        }
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.getBytes(buffer.readerIndex(), bytes);
        Minecraft client = Minecraft.getInstance();
        context.enqueueWork(() -> {
            if (connection != context.getNetworkManager()) {
                return;
            }
            GalPacket packet = GalPacket.decode(bytes);
            if (packet != null && packet.kind == GalPacket.Kind.RESET) {
                closeSession(client);
            } else if (hasChannel(connection)) {
                gal.receive(client, bytes);
            }
        });
    }

    private void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        ClientPlayNetHandler handler = client.getConnection();
        NetworkManager active = handler == null ? null : handler.getConnection();
        if (active != null && !active.isConnected()) {
            active = null;
        }
        if (active != null || (connection != null && !connection.isConnected())) {
            selectConnection(client, active);
        }
        boolean advertised = active != null && hasChannel(active);
        if (!advertised && gal.isReady(client)) {
            closeSession(client);
        }
        long now = System.nanoTime();
        if (advertised && !gal.isReady(client) && (lastHello == 0 || now - lastHello >= HELLO_INTERVAL)) {
            lastHello = now;
            gal.begin(client);
        }
        gal.expire();
    }

    private void closeSession(Minecraft client) {
        boolean ready = gal.isReady(client);
        lastHello = 0;
        gal.close(client);
        if (ready) {
            for (Consumer<Minecraft> listener : new ArrayList<>(sessionClosed)) {
                try {
                    listener.accept(client);
                } catch (RuntimeException failure) {
                    LOG.warn("MasterGAL session listener failed", failure);
                }
            }
        }
    }
}
