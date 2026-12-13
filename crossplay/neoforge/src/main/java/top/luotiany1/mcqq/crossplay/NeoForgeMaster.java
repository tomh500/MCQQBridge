package top.luotiany1.mcqq.crossplay;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.netty.handler.codec.DecoderException;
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
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(value = "neoforgemaster", dist = Dist.CLIENT)
public final class NeoForgeMaster {
    private static final Logger LOG = LoggerFactory.getLogger(NeoForgeMaster.class);
    private static final byte[] EMPTY = new byte[0];
    private static final long HELLO_INTERVAL = TimeUnit.SECONDS.toNanos(2);
    private static final GalEndpoint<Minecraft> GAL = new GalEndpoint<>(true, NeoForgeMaster::send,
            failure -> LOG.warn("MasterGAL handler failed", failure));
    private static final GalEventApi<Minecraft> EVENTS = new GalEventApi<>(GAL);
    private static final List<Consumer<Minecraft>> SESSION_CLOSED = new ArrayList<>();

    private final ServerContent content = new ServerContent(GAL);
    private MenuScreen openMenu;
    private ClientPacketListener connection;
    private boolean available;
    private long lastHello;

    public NeoForgeMaster(IEventBus modBus) {
        modBus.addListener(this::registerPayload);
        content.onCatalog(top.luotiany1.mcqq.clientsdk.ClientContent::update);
        GAL.onRequest("mastergal:sdk_profile_v1", (client, payload) -> payload.length == 0
                ? ("neoforge|" + SharedConstants.getCurrentVersion().id() + "|"
                    + net.neoforged.fml.ModList.get().getModContainerById("neoforge")
                        .map(mod -> mod.getModInfo().getVersion().toString()).orElse("unknown")
                    + "|" + top.luotiany1.mcqq.clientsdk.ClientContent.viewers()).getBytes(StandardCharsets.US_ASCII)
                : null);
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAbove(VanillaGuiLayers.FOOD_LEVEL,
                Identifier.parse("mastergal:server_status_rows"), (graphics, delta) -> content.render(graphics)));
        GAL.onRequest("mastergal:menu_render_version", (client, bytes) -> bytes.length == 0 ? new byte[] {2} : null);
        GAL.onEvent("mastergal:menu_open", (client, bytes) -> {
            GalMenu.Frame frame = GalMenu.decode(bytes);
            if (frame != null && frame.menu != null) {
                openMenu = new MenuScreen(client, frame.id, frame.menu);
                client.gui.setScreen(openMenu);
            }
        });
        modBus.addListener(this::registerClientHandler);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::registerCommands);
        GAL.onRequest("mastergal:client_info", (client, ignored) ->
                SharedConstants.getCurrentVersion().id().getBytes(StandardCharsets.UTF_8));
        GAL.onEvent("mastergal:notice", (client, bytes) ->
                message(client, "MasterGAL: " + new String(bytes, StandardCharsets.UTF_8)));
        GAL.onReady(client -> LOG.info("MasterGAL session ready"));
    }

    public static GalApi<Minecraft> api() {
        return GAL;
    }

    public static GalEventApi<Minecraft> events() {
        return EVENTS;
    }

    public static void onSessionClosed(Consumer<Minecraft> listener) {
        SESSION_CLOSED.add(Objects.requireNonNull(listener));
    }

    private void registerPayload(RegisterPayloadHandlersEvent event) {
        // Bukkit sends the GAL frame directly, with no NeoForge length prefix.
        event.registrar("1").optional().playBidirectional(GalPayload.TYPE, GalPayload.CODEC,
                (payload, context) -> {});
    }

    private void registerClientHandler(RegisterClientPayloadHandlersEvent event) {
        event.register(GalPayload.TYPE, (payload, context) -> {
            Minecraft client = Minecraft.getInstance();
            ClientPacketListener active = client.getConnection();
            if (active == null || active.getConnection() != context.connection()) {
                return;
            }
            selectConnection(client, active);
            GalPacket frame = GalPacket.decode(payload.bytes);
            if (frame != null && frame.kind == GalPacket.Kind.RESET) {
                closeSession(client);
            } else if (frame != null) {
                GAL.receive(client, payload.bytes);
            }
        });
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        ClientPacketListener active = client.getConnection();
        if (active != null && !active.getConnection().isConnected()) {
            active = null;
        }
        selectConnection(client, active);
        boolean advertised = active != null && NetworkRegistry.hasChannel(active, GalPayload.TYPE.id());
        if (available && !advertised) {
            closeSession(client);
        }
        available = advertised;

        long now = System.nanoTime();
        if (available && !GAL.isReady(client) && (lastHello == 0 || now - lastHello >= HELLO_INTERVAL)) {
            lastHello = now;
            GAL.begin(client);
        }
        GAL.expire();
    }

    private void selectConnection(Minecraft client, ClientPacketListener active) {
        if (connection != active) {
            closeSession(client);
            connection = active;
            available = false;
        }
    }

    private void closeSession(Minecraft client) {
        boolean ready = GAL.isReady(client);
        lastHello = 0;
        GAL.close(client);
        content.reset(client);
        if (openMenu != null) client.gui.setScreen(null);
        if (ready) {
            for (Consumer<Minecraft> listener : List.copyOf(SESSION_CLOSED)) {
                try {
                    listener.accept(client);
                } catch (RuntimeException failure) {
                    LOG.warn("MasterGAL session listener failed", failure);
                }
            }
        }
    }

    private static void send(Minecraft client, byte[] bytes) {
        ClientPacketListener active = client.getConnection();
        if (active != null && NetworkRegistry.hasChannel(active, GalPayload.TYPE.id())) {
            active.send(new ServerboundCustomPayloadPacket(
                    new GalPayload(bytes)));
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
                GAL.sendEvent(client, "mastergal:menu_result", GalMenu.encodeResult(id, selected));
                client.gui.setScreen(null);
            }
        }
    }

    private void registerCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(LiteralArgumentBuilder.<CommandSourceStack>literal("galcontent")
                .executes(context -> content.open()));
        event.getDispatcher().register(LiteralArgumentBuilder.<CommandSourceStack>literal("crossplayprobe")
                .executes(context -> {
                    Minecraft client = Minecraft.getInstance();
                    if (!GAL.canRequest(client, "mastergal:world")) {
                        message(client, "MasterGAL world query is unavailable.");
                        return 0;
                    }
                    GAL.request(client, "mastergal:world", EMPTY).whenComplete((bytes, failure) ->
                            message(client, failure == null ? "World: " + new String(bytes, StandardCharsets.UTF_8)
                                    : "MasterGAL world query failed."));
                    return Command.SINGLE_SUCCESS;
                }));
        event.getDispatcher().register(LiteralArgumentBuilder.<CommandSourceStack>literal("crossplayevent")
                .executes(context -> GAL.sendEvent(Minecraft.getInstance(), "mastergal:client_event", EMPTY)
                        ? Command.SINGLE_SUCCESS : 0));
    }

    private static void message(Minecraft client, String text) {
        if (client.player != null) {
            client.player.sendSystemMessage(Component.literal(text));
        }
    }

    private record GalPayload(byte[] bytes) implements CustomPacketPayload {
        private static final Type<GalPayload> TYPE = new Type<>(Identifier.parse(GalPacket.CLIENT_CHANNEL));
        private static final StreamCodec<FriendlyByteBuf, GalPayload> CODEC =
                CustomPacketPayload.codec((payload, buffer) -> buffer.writeBytes(payload.bytes), buffer -> {
                    if (buffer.readableBytes() > GalPacket.MAX_FRAME) {
                        throw new DecoderException("MasterGAL frame exceeds its maximum size");
                    }
                    byte[] bytes = new byte[buffer.readableBytes()];
                    buffer.readBytes(bytes);
                    return new GalPayload(bytes);
                });

        @Override
        public Type<GalPayload> type() {
            return TYPE;
        }
    }
}
