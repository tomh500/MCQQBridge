package top.luotiany1.mcqq.crossplay;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import java.lang.reflect.Method;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.network.CustomPayloadEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraft.resources.Identifier;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.ChannelListManager;
import net.minecraftforge.network.EventNetworkChannel;
import net.minecraftforge.network.NetworkInstance;
import net.minecraftforge.network.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * TODO Maintain this transport against Forge 26.2 and the latest official release.
 * TODO Add narrower adapters for older Forge networking and runtime mappings before listing those versions.
 * TODO Evaluate a separate NeoForge adapter with its configuration/play payload registration.
 */
final class ForgeModernClient implements ForgeClient {
    private static final Logger LOG = LoggerFactory.getLogger("ForgeMaster");
    private static final byte[] EMPTY = new byte[0];
    private static final long HELLO_INTERVAL = TimeUnit.SECONDS.toNanos(2);

    private final GalEndpoint<Minecraft> gal = new GalEndpoint<>(true,
            (client, bytes) -> send(this.current, this.galTransport, bytes),
            failure -> LOG.warn("MasterGAL handler failed", failure));
    private final GalEventApi<Minecraft> events = new GalEventApi<>(gal);
    private final List<Consumer<Minecraft>> sessionClosed = new ArrayList<>();
    private EventNetworkChannel galTransport;
    private EventNetworkChannel probeTransport;
    private Connection current;
    private boolean galAdvertised;
    private boolean probeAdvertised;
    private long lastHello;
    private int nextProbe;
    private int pendingProbe;
    private long probeDeadline;
    private MenuScreen openMenu;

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
        galTransport = ChannelBuilder.named(GalPacket.CLIENT_CHANNEL).optional().eventNetworkChannel()
                .addListener(event -> read(event, GalPacket.MAX_FRAME, this::receiveGal));
        probeTransport = ChannelBuilder.named(ProbeFrame.CLIENT_CHANNEL).optional().eventNetworkChannel()
                .addListener(event -> read(event, ProbeFrame.MAX_BYTES, this::receiveProbe));

        observeRegistration();
        // CONTENT_26: excluded from the generated mapped 1.21 client.
        String mc = SharedConstants.getCurrentVersion().id();
        if ("26.2".equals(mc) || "26.3".equals(mc)) ForgeContent.install(this);
        // END_CONTENT_26

        gal.onRequest("mastergal:client_info", (client, payload) ->
                SharedConstants.getCurrentVersion().id().getBytes(StandardCharsets.UTF_8));
        gal.onRequest("mastergal:menu_render_version", (client, payload) -> payload.length == 0 ? new byte[] {2} : null);
        gal.onEvent("mastergal:notice", (client, payload) ->
                message(client, "收到 Spigot 事件，当前世界：" + new String(payload, StandardCharsets.UTF_8)));
        gal.onEvent("mastergal:menu_open", (client, payload) -> {
            GalMenu.Frame frame = GalMenu.decode(payload);
            if (frame != null && frame.menu != null) {
                openMenu = new MenuScreen(client, frame.id, frame.menu);
                showMenuScreen(client, openMenu);
            }
        });
        TickEvent.RenderTickEvent.Post.BUS.addListener(event -> tick(Minecraft.getInstance()));
        RegisterClientCommandsEvent.BUS.addListener(event -> {
            event.getDispatcher().register(LiteralArgumentBuilder.<CommandSourceStack>literal("crossplayprobe")
                    .executes(context -> probe(Minecraft.getInstance())));
            event.getDispatcher().register(LiteralArgumentBuilder.<CommandSourceStack>literal("crossplayevent")
                    .executes(context -> {
                        Minecraft client = Minecraft.getInstance();
                        if (gal.sendEvent(client, "mastergal:client_event", EMPTY)) {
                            return 1;
                        }
                        message(client, "当前后端未启用 MasterGAL 事件。");
                        return 0;
                    }));
        });
    }

    private void observeRegistration() {
        Identifier register = Identifier.withDefaultNamespace("register");
        Identifier unregister = Identifier.withDefaultNamespace("unregister");
        // Initialize Forge's channel first. It owns both vanilla registration IDs.
        ChannelListManager.NAME.toString();
        NetworkInstance builtIn = NetworkRegistry.findTarget(register);
        if (builtIn != null) {
            builtIn.addListener(event -> {
                if (!event.getSource().isClientSide()
                        || (!register.equals(event.getChannel()) && !unregister.equals(event.getChannel()))) {
                    return;
                }
                FriendlyByteBuf buffer = event.getPayload();
                // Forge's listener decoded this buffer before dispatch reaches us.
                if (buffer == null || buffer.writerIndex() > 32767) {
                    return;
                }
                byte[] bytes = new byte[buffer.writerIndex()];
                buffer.getBytes(0, bytes);
                Minecraft client = Minecraft.getInstance();
                Connection connection = event.getSource().getConnection();
                boolean adding = register.equals(event.getChannel());
                client.execute(() -> registrations(client, connection, bytes, adding));
            });
        }
    }

    private void registrations(Minecraft client, Connection connection, byte[] bytes, boolean adding) {
        if (!connection.isConnected() || (current != null && current != connection && current.isConnected())) {
            return;
        }
        selectConnection(client, connection);
        for (String name : new String(bytes, StandardCharsets.UTF_8).split(String.valueOf((char) 0))) {
            if (GalPacket.CLIENT_CHANNEL.equals(name)) {
                galAdvertised = adding;
                if (!adding) {
                    closeSession(client);
                }
            } else if (ProbeFrame.CLIENT_CHANNEL.equals(name)) {
                probeAdvertised = adding;
                if (!adding) {
                    pendingProbe = 0;
                }
            }
        }
        beginIfAvailable(client, System.nanoTime());
    }

    private void selectConnection(Minecraft client, Connection connection) {
        if (current != connection) {
            current = connection;
            galAdvertised = false;
            probeAdvertised = false;
            closeSession(client);
        }
    }

    private void receiveGal(Minecraft client, Connection connection, byte[] bytes) {
        if (connection != current) {
            return;
        }
        GalPacket frame = GalPacket.decode(bytes);
        if (frame != null && frame.kind == GalPacket.Kind.RESET) {
            closeSession(client);
        } else if ((galAdvertised || galTransport.isRemotePresent(connection))) {
            gal.receive(client, bytes);
        }
    }

    private void receiveProbe(Minecraft client, Connection connection, byte[] bytes) {
        ProbeFrame response = ProbeFrame.decode(bytes);
        if (connection != current || pendingProbe == 0 || response == null
                || response.id != pendingProbe || response.kind == ProbeFrame.Kind.REQUEST) {
            return;
        }
        pendingProbe = 0;
        message(client, response.kind == ProbeFrame.Kind.SUCCESS
                ? "当前世界：" + response.world : "当前后端暂未响应。");
    }

    private int probe(Minecraft client) {
        if (gal.canRequest(client, "mastergal:world")) {
            gal.request(client, "mastergal:world", EMPTY).whenComplete((world, failure) ->
                    message(client, failure == null ? "当前世界：" + new String(world, StandardCharsets.UTF_8)
                            : "当前后端暂未响应。"));
            return 1;
        }
        if (current == null || !probeAdvertised && !probeTransport.isRemotePresent(current)) {
            message(client, "当前服务器未启用跨端通信。");
            return 0;
        }
        if (pendingProbe != 0) {
            message(client, "正在等待上一条跨端通信请求。");
            return 0;
        }
        if (++nextProbe == 0) {
            ++nextProbe;
        }
        pendingProbe = nextProbe;
        probeDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        send(current, probeTransport, ProbeFrame.request(pendingProbe));
        return 1;
    }

    private void tick(Minecraft client) {
        ClientPacketListener handler = client.getConnection();
        Connection active = handler == null ? null : handler.getConnection();
        if (active != null && !active.isConnected()) {
            active = null;
        }
        if (active != null) {
            selectConnection(client, active);
        } else if (current != null && !current.isConnected()) {
            selectConnection(client, null);
        }
        long now = System.nanoTime();
        beginIfAvailable(client, now);
        gal.expire();
        if (pendingProbe != 0 && now - probeDeadline >= 0) {
            pendingProbe = 0;
            message(client, "跨端通信请求超时。");
        }
    }

    private void beginIfAvailable(Minecraft client, long now) {
        if (current != null && current.getProtocol() == ConnectionProtocol.PLAY
                && !gal.isReady(client) && (galAdvertised || galTransport.isRemotePresent(current))
                && (lastHello == 0 || now - lastHello >= HELLO_INTERVAL)) {
            lastHello = now;
            gal.begin(client);
        }
    }

    private void closeSession(Minecraft client) {
        boolean ready = gal.isReady(client);
        lastHello = 0;
        pendingProbe = 0;
        gal.close(client);
        if (openMenu != null) {
            showMenuScreen(client, null);
        }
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

    private static void showMenuScreen(Minecraft client, Screen screen) {
        // The universal adapter spans 26.1's Minecraft setter and 26.2+'s Gui setter.
        Object owner = client.gui;
        try {
            Method setter;
            try {
                setter = owner.getClass().getMethod("setScreen", Screen.class);
            } catch (NoSuchMethodException movedToGui) {
                owner = client;
                setter = client.getClass().getMethod("setScreen", Screen.class);
            }
            setter.invoke(owner, screen);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not set the GAL menu screen", failure);
        }
    }

    private static void send(Connection connection, EventNetworkChannel channel, byte[] bytes) {
        if (connection != null && connection.isConnected()) {
            channel.send(new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes)), connection);
        }
    }

    private interface Receiver {
        void receive(Minecraft client, Connection connection, byte[] bytes);
    }

    private static void read(CustomPayloadEvent event, int limit, Receiver receiver) {
        if (!event.getSource().isClientSide()) {
            return;
        }
        event.getSource().setPacketHandled(true);
        FriendlyByteBuf buffer = event.getPayload();
        if (buffer == null || buffer.readableBytes() > limit) {
            return;
        }
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.getBytes(buffer.readerIndex(), bytes);
        Minecraft client = Minecraft.getInstance();
        Connection connection = event.getSource().getConnection();
        client.execute(() -> receiver.receive(client, connection, bytes));
    }

    private static void message(Minecraft client, String value) {
        if (client.player != null) {
            client.player.sendSystemMessage(Component.literal(value));
        }
    }

    private final class MenuScreen extends Screen {
        private final Minecraft client;
        private final int id;
        private final GalMenu menu;
        private boolean replied;

        MenuScreen(Minecraft client, int id, GalMenu menu) {
            super(Component.literal(menu.title));
            this.client = client;
            this.id = id;
            this.menu = menu;
        }

        @Override
        protected void init() {
            int columns = 4;
            int gap = 6;
            int buttonWidth = Math.min(160, Math.max(24, (width - 32 - gap * (columns - 1)) / columns));
            int left = (width - columns * buttonWidth - (columns - 1) * gap) / 2;
            int top = Math.max(64, (height - 4 * 36) / 2);
            for (int i = 0; i < menu.buttons.size(); i++) {
                int selected = i;
                addRenderableWidget(Button.builder(Component.literal(menu.buttons.get(i).label),
                                button -> reply(selected))
                        .bounds(left + i % columns * (buttonWidth + gap), top + i / columns * 36,
                                buttonWidth, 30).build());
            }
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
            super.extractRenderState(graphics, x, y, delta);
            graphics.centeredText(font, title, width / 2, 24, 0xFFFFFFFF);
            graphics.centeredText(font, Component.literal(menu.content), width / 2, 44, 0xFFC8C8C8);
        }

        @Override
        public void onClose() {
            reply(GalMenu.CLOSED);
        }

        @Override
        public void removed() {
            if (openMenu == this) {
                openMenu = null;
            }
            super.removed();
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        private void reply(int selected) {
            if (!replied) {
                replied = true;
                gal.sendEvent(client, "mastergal:menu_result", GalMenu.encodeResult(id, selected));
                showMenuScreen(client, null);
            }
        }
    }
}
