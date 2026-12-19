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
import net.minecraft.client.input.MouseButtonEvent;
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
 * Maintain this transport against Forge 26.2, 26.3 and 26.4.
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
        if (GalGeneration.hasContent(mc)) ForgeContent.install(this);
        if (GalGeneration.hasContent(mc)) ForgeNative.install(gal);
        // END_CONTENT_26

        gal.onRequest("mastergal:client_info", (client, payload) ->
                SharedConstants.getCurrentVersion().id().getBytes(StandardCharsets.UTF_8));
        gal.onRequest("mastergal:menu_render_version", (client, payload) -> payload.length == 0 ? new byte[] {2} : null);
        gal.onEvent("mastergal:notice", (client, payload) ->
                message(client, "收到 Spigot 事件，当前世界：" + new String(payload, StandardCharsets.UTF_8)));
        java.util.function.BiConsumer<Minecraft, byte[]> open = (client, payload) -> {
            GalMenu.Frame frame = GalMenu.decode(payload);
            if (frame != null && frame.menu != null) {
                openMenu = new MenuScreen(client, frame.id, frame.menu);
                showMenuScreen(client, openMenu);
            }
        };
        gal.onEvent("mastergal:menu_open", open);
        gal.onEvent("mastergal:canvas_open", open);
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

    static final class MenuGrid {
        final int count, columns, gap, inner, height, left, top, lineCount, tileWidth, tileHeight, buttonTop;

        static int innerWidth(int width, int count) {
            return Math.min(width - 32, count == 1 ? 240 : count <= 4 ? 360 : 496);
        }

        MenuGrid(int width, int screenHeight, int count, int lines) {
            this.count = count;
            inner = innerWidth(width, count);
            gap = screenHeight < 260 ? 3 : 5;
            int preferred = count <= 2 ? count : count <= 4 ? 2 : count <= 9 ? 3 : 4;
            int fitting = Math.max(1, (inner + gap) / 94);
            int minimum = (count + 5) / 6;
            columns = Math.min(count, Math.max(minimum, Math.min(preferred, fitting)));
            int rows = (count + columns - 1) / columns;
            int space = screenHeight - 32 - 21 - gap * (rows - 1);
            lineCount = Math.min(lines, Math.max(1, Math.min(5, (space - rows * 24) / 11)));
            tileWidth = (inner - gap * (columns - 1)) / columns;
            tileHeight = Math.min(38, (space - lineCount * 11) / rows);
            height = 21 + lineCount * 11 + rows * tileHeight + (rows - 1) * gap;
            left = (width - inner) / 2;
            top = (screenHeight - height) / 2;
            buttonTop = top + 21 + lineCount * 11;
        }

        int x(int index) {
            int rowItems = Math.min(columns, count - index / columns * columns);
            int rowWidth = rowItems * tileWidth + (rowItems - 1) * gap;
            return left + (inner - rowWidth) / 2 + index % columns * (tileWidth + gap);
        }

        int y(int index) {
            return buttonTop + index / columns * (tileHeight + gap);
        }
    }

    private final class MenuScreen extends GalScreen {
        private final Minecraft client;
        private final int id;
        private final GalMenu menu;
        private final GalCanvas.View view;
        private boolean replied;

        MenuScreen(Minecraft client, int id, GalMenu menu) {
            super(Component.literal(menu.title));
            this.client = client;
            this.id = id;
            this.menu = menu;
            this.view = menu.canvas == null ? null : new GalCanvas.View(menu.canvas);
        }

        private final List<Button> controls = new ArrayList<>();
        private final List<Identifier> icons = new ArrayList<>();
        private List<net.minecraft.util.FormattedCharSequence> lines;
        private MenuGrid grid;
        private int firstLine;
        private String heading;

        private String clip(String value, int space) {
            return font.width(value) <= space ? value
                    : font.plainSubstrByWidth(value, Math.max(0, space - font.width("…"))) + "…";
        }

        private Identifier panel,banner,card,hover;
        private Identifier artwork(String file) {
            String path=menu.buttons.get(0).texture;
            int split=path.lastIndexOf('/');
            return split<0?null:texture(path.substring(0,split+1)+file+".png");
        }
        private void image(GuiGraphicsExtractor g,Identifier id,int x,int y,int w,int h) {
            if (id!=null) g.blit(id,x,y,x+w,y+h,0F,1F,0F,1F);
        }
        private Identifier texture(String path) {
            if (path == null || path.isEmpty()) return null;
            Identifier location = Identifier.tryParse("minecraft:" + (path.endsWith(".png") ? path : path + ".png"));
            return location != null && client.getResourceManager().getResource(location).isPresent() ? location : null;
        }

        @Override
        protected void init() {
            if (view != null) {
                icons.clear();
                for (GalMenu.Button option : menu.buttons) icons.add(texture(option.texture));
                return;
            }
            panel=artwork("panel");
            banner=artwork("banner");
            card=artwork("card");
            hover=artwork("hover");
            controls.clear();
            icons.clear();
            int count = menu.buttons.size();
            int inner = MenuGrid.innerWidth(width, count);
            lines = font.split(Component.literal(menu.content), inner - 12);
            grid = new MenuGrid(width, height, count, lines.size());
            firstLine = Math.max(0, Math.min(firstLine, lines.size() - grid.lineCount));
            heading = clip(menu.title, grid.inner - 8);
            for (int i = 0; i < count; i++) {
                int selected = i;
                GalMenu.Button option = menu.buttons.get(i);
                icons.add(texture(option.texture));
                // Keep native focus, keyboard, narration, hit testing and confirmation sound.
                controls.add(addWidget(Button.builder(Component.literal(option.label), button -> reply(selected))
                        .bounds(grid.x(i), grid.y(i), grid.tileWidth, grid.tileHeight).build()));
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
            int index = view.release(event.x(), event.y());
            if (index >= 0 && index < menu.buttons.size()) reply(index);
            return true;
        }

        @Override
        public boolean mouseScrolled(double x, double y, double dx, double dy) {
            if (view != null) {
                view.scroll(x, y, dy);
                return true;
            }
            if (dy == 0 || lines.size() <= grid.lineCount) return super.mouseScrolled(x, y, dx, dy);
            firstLine = Math.max(0, Math.min(lines.size() - grid.lineCount, firstLine + (dy < 0 ? 1 : -1)));
            return true;
        }

        @Override
        public void drawContents(GuiGraphicsExtractor graphics, int x, int y, float delta) {
            super.drawContents(graphics, x, y, delta);
            if (view != null) {
                view.render(width, height, x, y, new ForgeCanvas(menu, width) {
                    public void fill(int left, int top, int w, int h, int color) {
                        graphics.fill(left, top, left + w, top + h, color);
                    }
                    boolean image(int index, int left, int top, int size) {
                        Identifier icon = icons.get(index);
                        MenuScreen.this.image(graphics, icon, left, top, size, size);
                        return icon != null;
                    }
                    void text(String value, int cx, int top, int limit, int color) {
                        graphics.centeredText(font, clip(value, limit), cx, top, color);
                    }
                });
                return;
            }
            int l = grid.left, t = grid.top, r = l + grid.inner, b = t + grid.height;
            graphics.fill(l - 11, t - 9, r + 11, b + 13, 0x62040B18);
            graphics.fill(l - 9, t - 9, r + 9, b + 9, 0xFF294660);
            graphics.fill(l - 8, t - 8, r + 8, b + 8, 0xFF102039);
            graphics.fill(width / 2 - 17, t - 9, width / 2 + 17, t - 7, 0xFF56E0C4);
            image(graphics,panel,l-8,t-8,r-l+16,b-t+16);
            image(graphics,banner,l-6,t-6,r-l+12,grid.y(0)-t+3);
            graphics.centeredText(font, heading, width / 2, t + 2, 0xFFFFFFFF);
            for (int n = 0; n < grid.lineCount; n++) {
                graphics.centeredText(font, lines.get(firstLine + n), width / 2, t + 17 + n * 11, 0xFFC7D9E9);
            }
            if (lines.size() > grid.lineCount) {
                int track = grid.lineCount * 11;
                int thumb = Math.max(3, track * grid.lineCount / lines.size());
                int start = t + 16 + (track - thumb) * firstLine / (lines.size() - grid.lineCount);
                graphics.fill(r - 2, t + 16, r, t + 16 + track, 0xFF344B67);
                graphics.fill(r - 2, start, r, start + thumb, 0xFF56E0C4);
            }
            for (int i = 0; i < controls.size(); i++) {
                Button button = controls.get(i);
                int bx = grid.x(i), by = grid.y(i), bw = grid.tileWidth, bh = grid.tileHeight;
                boolean highlighted = (x >= button.getX() && x < button.getX() + button.getWidth() && y >= button.getY() && y < button.getY() + button.getHeight()) || button.isFocused();
                graphics.fill(bx, by, bx + bw, by + bh, highlighted ? 0xFF56E0C4 : 0xFF304D69);
                graphics.fill(bx + 1, by + 1, bx + bw - 1, by + bh - 1, highlighted ? 0xFF185160 : 0xFF192F4C);
                image(graphics,highlighted?hover:card,bx,by,bw,bh);
                Identifier icon = icons.get(i);
                int side = Math.min(20, bh - 4);
                boolean artwork = icon != null && side >= 10 && bw > side + 36;
                int textLeft = bx + 4;
                if (artwork) {
                    image(graphics,icon,bx+5,by+(bh-side)/2,side,side);
                    textLeft += side + 4;
                }
                String label = menu.buttons.get(i).label;
                int available = bx + bw - 4 - textLeft;
                int center = textLeft + available / 2;
                if (bh >= 24 && font.width(label) > available) {
                    String first = font.plainSubstrByWidth(label, available);
                    graphics.centeredText(font, first, center, by + bh / 2 - 10, 0xFFFFFFFF);
                    graphics.centeredText(font, clip(label.substring(first.length()), available),
                            center, by + bh / 2 + 1, 0xFFFFFFFF);
                } else {
                    graphics.centeredText(font, clip(label, available), center, by + (bh - 8) / 2, 0xFFFFFFFF);
                }
            }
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
