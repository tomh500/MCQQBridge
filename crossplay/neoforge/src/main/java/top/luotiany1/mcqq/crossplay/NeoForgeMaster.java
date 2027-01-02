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
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.client.gui.screens.Screen;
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

    private final ServerContent content;
    private MenuScreen openMenu;
    private ClientPacketListener connection;
    private boolean available;
    private long lastHello;

    public NeoForgeMaster(IEventBus modBus) {
        boolean maintained = java.util.Arrays.asList("26.2", "26.3", "26.4", "26.4.1")
                .contains(SharedConstants.getCurrentVersion().id());
        content = maintained ? new ServerContent(GAL) : null;
        modBus.addListener(this::registerPayload);
        GAL.onRequest("mastergal:sdk_profile_v1", (client, payload) -> payload.length == 0
                ? ("neoforge|" + SharedConstants.getCurrentVersion().id() + "|"
                    + net.neoforged.fml.ModList.get().getModContainerById("neoforge")
                        .map(mod -> mod.getModInfo().getVersion().toString()).orElse("unknown")
                    + "|" + (maintained ? top.luotiany1.mcqq.clientsdk.ClientContent.viewers() : "compatibility")).getBytes(StandardCharsets.US_ASCII)
                : null);
        // TODO Lazy maintenance: unknown releases keep transport without advertising optional rendering.
        if (maintained) {
            NeoForgeNative.install(modBus, GAL);
            content.onCatalog(top.luotiany1.mcqq.clientsdk.ClientContent::update);
            try {
                String hud = GalGeneration.latest(SharedConstants.getCurrentVersion().id()) ? "NeoForgeHud264" : "NeoForgeHud262";
                Class.forName("top.luotiany1.mcqq.crossplay." + hud)
                        .getMethod("install", IEventBus.class, Consumer.class).invoke(null, modBus,
                                (Consumer<GuiGraphicsExtractor>) content::render);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot register MasterGAL HUD", failure);
            }
            GAL.onRequest("mastergal:menu_render_version", (client, bytes) -> bytes.length == 0 ? new byte[] {2} : null);
            GAL.onEvent("mastergal:menu_open", this::showMenu);
            GAL.onEvent("mastergal:canvas_open", this::showMenu);
        } else {
            LOG.warn("Unverified Minecraft {}; enabling communication only", SharedConstants.getCurrentVersion().id());
        }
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
        if (content != null) content.reset(client);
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

    private void showMenu(Minecraft client, byte[] bytes) {
        GalMenu.Frame frame = GalMenu.decode(bytes);
        if (frame != null && frame.menu != null) {
            openMenu = new MenuScreen(client, frame.id, frame.menu);
            client.gui.setScreen(openMenu);
        }
    }

    private final class MenuScreen extends GalScreen {
        private final Minecraft client;
        private final int id;
        private final GalMenu menu;
        private final GalCanvas.View view;
        private final List<Identifier> icons = new ArrayList<>();
        private boolean replied;

        MenuScreen(Minecraft client, int id, GalMenu menu) {
            super(Component.literal(menu.title));
            this.client = client;
            this.id = id;
            this.menu = menu;
            view = menu.canvas == null ? null : new GalCanvas.View(menu.canvas);
        }

        private MenuLayout layout;
        private Identifier panel,banner;

        private Identifier skin(String name) {
            String first=menu.buttons.get(0).texture;
            int split=first.lastIndexOf('/');
            if (split<0) return null;
            Identifier id=Identifier.parse("minecraft:"+first.substring(0,split+1)+name+".png");
            return client.getResourceManager().getResource(id).isPresent()?id:null;
        }
        private List<FormattedCharSequence> titles;
        private List<FormattedCharSequence> hints;

        @Override
        protected void init() {
            if (view != null) {
                icons.clear();
                for (GalMenu.Button option : menu.buttons) icons.add(MenuButton.icon(client, option.texture));
                return;
            }
            panel=skin("panel");
            banner=skin("banner");
            int textWidth = MenuLayout.panelWidth(width, menu.buttons.size()) - 28;
            titles = font.split(title, textWidth);
            hints = menu.content.isEmpty() ? List.of() : font.split(Component.literal(menu.content), textWidth);
            int textHeight = Math.min(2, titles.size()) * 11 + Math.min(3, hints.size()) * 10;
            layout = MenuLayout.measure(width, height, menu.buttons.size(), textHeight);
            for (int i = 0; i < menu.buttons.size(); i++) {
                int selected = i;
                addRenderableWidget(new MenuButton(client, menu.buttons.get(i), layout, i, button -> reply(selected)));
            }
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
            if (view == null) return super.mouseClicked(event, twice);
            if (event.button() != 0) return false;
            view.press(event.x(), event.y());
            return true;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
            if (view == null) return super.mouseDragged(event, dx, dy);
            if (event.button() != 0) return false;
            view.drag(event.x(), event.y());
            return true;
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            if (view == null) return super.mouseReleased(event);
            if (event.button() != 0) return false;
            int selected = view.release(event.x(), event.y());
            if (selected >= 0 && selected < menu.buttons.size()) reply(selected);
            return true;
        }

        @Override
        public boolean mouseScrolled(double x, double y, double dx, double dy) {
            if (view == null) return super.mouseScrolled(x, y, dx, dy);
            view.scroll(x, y, dy);
            return true;
        }

        @Override
        public void drawContents(GuiGraphicsExtractor g, int x, int y, float delta) {
            if (view != null) {
                view.render(width, height, x, y, new GalCanvas.Painter() {
                    public void fill(int left, int top, int w, int h, int color) {
                        g.fill(left, top, left + w, top + h, color);
                    }

                    public void icon(int index, int left, int top, int size) {
                        Identifier sprite = icons.get(index);
                        if (sprite == null) {
                            fill(left, top, size, size, 0xff33485a);
                            if (size >= 10) g.centeredText(font, "?", left + size / 2, top + (size - 9) / 2, 0xffd4ebff);
                        } else {
                            g.blit(sprite, left, top, left + size, top + size, 0F, 1F, 0F, 1F);
                        }
                    }

                    public void label(int index, int centerX, int top) {
                        String value = index == -1 ? menu.title : index == -2 ? menu.content : menu.buttons.get(index).label;
                        int side = Math.min(100, width / 4);
                        int limit = index == -2 ? width - side - 108 : centerX <= side ? side - 8 : 88;
                        if (limit > 0) g.centeredText(font, font.plainSubstrByWidth(value, limit),
                                centerX, top, index == -2 ? 0xffc7d9e9 : 0xffffffff);
                    }
                });
                return;
            }
            int left = layout.left(), top = layout.top();
            int right = left + layout.width(), bottom = top + layout.height();
            g.fill(0, 0, width, height, 0x76051020);
            g.fill(left + 2, top + 3, right + 2, bottom + 3, 0x72040C18);
            g.fill(left, top, right, bottom, 0xFC102039);
            g.fill(left, top, right, top + 2, 0xFF56E0C4);
            if (panel != null) g.blit(panel,left,top,right,bottom,0F,1F,0F,1F);
            if (banner != null) g.blit(banner,left+2,top+2,right-2,layout.y(0)-3,0F,1F,0F,1F);
            int lineY = top + layout.padding();
            int titleCount = Math.min(2, titles.size());
            int hintCount = Math.min(3, hints.size());
            for (int i = 0; i < titleCount; i++, lineY += 11)
                g.centeredText(font, titles.get(i), width / 2, lineY, 0xFFFFFFFF);
            lineY += 2;
            for (int i = 0; i < hintCount && lineY + 9 < layout.y(0); i++, lineY += 10)
                g.centeredText(font, hints.get(i), width / 2, lineY, 0xFFB8D5E6);
            if ((titles.size() > titleCount || hints.size() > hintCount)
                    && x >= left && x < right && y >= top && y < layout.y(0)) {
                List<FormattedCharSequence> full = new ArrayList<>(titles);
                full.addAll(hints);
                g.setTooltipForNextFrame(full, x, y);
            }
            super.drawContents(g, x, y, delta);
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
        if (content != null) event.getDispatcher().register(LiteralArgumentBuilder.<CommandSourceStack>literal("galcontent")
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
