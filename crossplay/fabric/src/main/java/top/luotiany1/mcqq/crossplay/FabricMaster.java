package top.luotiany1.mcqq.crossplay;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.slf4j.LoggerFactory;

public final class FabricMaster implements MasterClient {
    private static final byte[] RESET = GalPacket.reset();
    private static final long TIMEOUT = TimeUnit.SECONDS.toNanos(6);
    private static final GalEndpoint<Minecraft> GAL = new GalEndpoint<>(true,
            (client, bytes) -> sendGal(bytes),
            failure -> LoggerFactory.getLogger("FabricMaster").warn("MasterGAL handler failed", failure));
    private static final GalEventApi<Minecraft> EVENTS = new GalEventApi<>(GAL);
    private int nextId;
    private long nextHello;
    private Connection negotiatedConnection;
    private PendingProbe pending;
    private final SwordGuardClient swordGuard = new SwordGuardClient(GAL);

    public static GalApi<Minecraft> api() {
        return GAL;
    }

    @Override
    public GalApi<?> getApi() {
        return api();
    }

    @Override
    public Object getPeer() {
        return Minecraft.getInstance();
    }

    public static void listenForEvent(String namespace, String system, String event,
                                      BiConsumer<Minecraft, Map<String, Object>> handler) {
        EVENTS.listenForEvent(namespace, system, event, handler);
    }

    public static boolean notifyToServer(String namespace, String system, String event, Map<String, Object> data) {
        return EVENTS.notifyPeer(Minecraft.getInstance(), namespace, system, event, data);
    }

    @Override
    public void onInitializeClient() {
        FabricNativeRegistry.install(GAL, net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry::register);
        registerTransport();
        GAL.onRequest("mastergal:client_info", (client, payload) -> FabricLoader.getInstance()
                .getModContainer("minecraft").orElseThrow().getMetadata().getVersion()
                .getFriendlyString().getBytes(StandardCharsets.UTF_8));
        GAL.onEvent("mastergal:notice", (client, payload) -> {
            if (client.player != null) {
                client.player.sendSystemMessage(Component.literal(
                        "收到 Spigot 事件，当前世界：" + new String(payload, StandardCharsets.UTF_8)));
            }
        });
        GAL.onEvent("mastergal:menu_open", this::openMenu);
        GAL.onEvent("mastergal:canvas_open", this::openMenu);
        GAL.onRequest("mastergal:menu_render_version", (client, payload) -> payload.length == 0 ? new byte[] {2} : null);
        swordGuard.register();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal("crossplayprobe")
                    .executes(context -> sendProbe(context.getSource())));
            dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal("crossplayevent")
                    .executes(context -> sendEvent(context.getSource())));
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> resetSession(client));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            if (negotiatedConnection == handler.getConnection()) {
                negotiatedConnection = null;
            }
            if (client.getConnection() == null || client.getConnection() == handler) {
                resetSession(client);
            }
        }));
        GAL.onReady(client -> {
            var handler = client.getConnection();
            if (handler != null) {
                negotiatedConnection = handler.getConnection();
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            long now = System.nanoTime();
            var handler = client.getConnection();
            boolean play = handler != null && handler.getConnection().getPacketListener() == handler;
            swordGuard.tickOrReset(client, play);
            if (client.player != null && play && !GAL.isReady(client)
                    && (nextHello == 0 || now - nextHello >= 0)
                    // Reconfiguration can clear Fabric's Play advertisement on the same proxy socket.
                    && (canSendGal() || handler.getConnection() == negotiatedConnection || isLocalDevelopmentConnection(handler.getConnection()))) {
                nextHello = now + TimeUnit.SECONDS.toNanos(2);
                GAL.begin(client);
            }
            GAL.expire();
            if (pending != null && now - pending.deadline() >= 0) {
                pending.source().sendError(Component.literal("跨端通信请求超时。"));
                pending = null;
            }
        });
    }

    private static boolean isLocalDevelopmentConnection(Connection connection) {
        // The loopback Bungee route can lose channel advertisement across its mixed-version backends.
        return connection.getRemoteAddress() instanceof java.net.InetSocketAddress address
                && address.getAddress() != null && address.getAddress().isLoopbackAddress();
    }

    private void resetSession(Minecraft client) {
        swordGuard.reset();
        pending = null;
        nextHello = 0;
        GAL.close(client);
        if (client.gui.screen() instanceof GalMenuScreen) {
            client.gui.setScreen(null);
        }
    }

    private void openMenu(Minecraft client, byte[] bytes) {
        GalMenu.Frame frame = GalMenu.decode(bytes);
        if (frame == null || frame.menu == null) {
            return;
        }
        // Draw the menu during the ordinary frame instead of forcing a render inside the network callback.
        client.gui.setScreen(new GalMenuScreen(client, frame.id, frame.menu));
    }

    private int sendEvent(FabricClientCommandSource source) {
        if (!GAL.sendEvent(Minecraft.getInstance(), "mastergal:client_event", new byte[0])) {
            source.sendError(Component.literal("当前后端未启用 MasterGAL 事件。"));
            return 0;
        }
        return 1;
    }

    private int sendProbe(FabricClientCommandSource source) {
        Minecraft client = Minecraft.getInstance();
        if (GAL.canRequest(client, "mastergal:world")) {
            GAL.request(client, "mastergal:world", new byte[0]).whenComplete((world, failure) -> {
                if (failure == null) {
                    source.sendFeedback(Component.literal("当前世界：" + new String(world, StandardCharsets.UTF_8)));
                } else {
                    source.sendError(Component.literal("当前后端暂未响应。"));
                }
            });
            return 1;
        }
        if (!canSendProbe()) {
            source.sendError(Component.literal("当前服务器未启用跨端通信。"));
            return 0;
        }
        if (pending != null) {
            source.sendError(Component.literal("正在等待上一条跨端通信请求。"));
            return 0;
        }
        int id = ++nextId;
        pending = new PendingProbe(id, System.nanoTime() + TIMEOUT, source);
        sendProbe(ProbeFrame.request(id));
        return 1;
    }

    private void receiveProbe(byte[] bytes) {
        ProbeFrame response = ProbeFrame.decode(bytes);
        if (pending == null || response == null || response.id != pending.id()
                || response.kind == ProbeFrame.Kind.REQUEST) {
            return;
        }
        FabricClientCommandSource source = pending.source();
        pending = null;
        if (response.kind == ProbeFrame.Kind.SUCCESS) {
            source.sendFeedback(Component.literal("当前世界：" + response.world));
        } else {
            source.sendError(Component.literal("当前后端暂未响应。"));
        }
    }

    private record PendingProbe(int id, long deadline, FabricClientCommandSource source) {}

    private static final class GalMenuScreen extends Screen {
        private final Minecraft client;
        private final int menuId;
        private final GalMenu menu;
        private GalCanvas.View view;
        private boolean replied;

        GalMenuScreen(Minecraft client, int menuId, GalMenu menu) {
            super(Component.literal(menu.title));
            this.client = client;
            this.menuId = menuId;
            this.menu = menu;
        }

        private final java.util.List<Button> tiles = new java.util.ArrayList<>();
        private final java.util.List<Identifier> textures = new java.util.ArrayList<>();
        private int columns, cell, row, left, top, panelWidth, rows, visibleLines;
        private Identifier banner, card, hover, panel;

        private Identifier artwork(String name) {
            String path=menu.buttons.get(0).texture;
            int split=path.lastIndexOf('/');
            if (split<0) return null;
            Identifier id=Identifier.parse("minecraft:"+path.substring(0,split+1)+name+".png");
            return client.getResourceManager().getResource(id).isPresent()?id:null;
        }

        private void image(GuiGraphicsExtractor graphics, Identifier id, int x, int y, int w, int h) {
            graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,id,x,y,0f,0f,w,h,w,h);
        }
        private java.util.List<net.minecraft.util.FormattedCharSequence> hint;

        @Override
        protected void init() {
            textures.clear();
            for (var option : menu.buttons) {
                String path = option.texture;
                Identifier icon = null;
                if (!path.isEmpty()) {
                    Identifier candidate = Identifier.parse("minecraft:" + (path.endsWith(".png") ? path : path + ".png"));
                    if (client.getResourceManager().getResource(candidate).isPresent()) icon = candidate;
                }
                textures.add(icon);
            }
            if (menu.canvas != null) {
                view = new GalCanvas.View(menu.canvas);
                return;
            }
            banner=artwork("banner");
            card=artwork("card");
            hover=artwork("hover");
            panel=artwork("panel");
            tiles.clear();
            int n = menu.buttons.size();
            columns = Math.min(n, n <= 8 && height >= 226 ? 2 : n <= 12 && height>=180 ? 3 : 4);
            rows = (n + columns - 1) / columns;
            cell = Math.min(154, (width - 34) / columns);
            panelWidth = cell * columns + 14;
            left = (width - panelWidth) / 2;
            hint = font.split(Component.literal(menu.content), panelWidth - 24);
            int base = banner==null ? 32 : 42;
            visibleLines = Math.min(hint.size(), Math.max(1, (height - base - 20 - rows * 24) / 10));
            int header = base + visibleLines * 10;
            row = Math.min(42, Math.max(19,(height - header - 20) / rows));
            top = (height - row * rows - header - 10) / 2;
            for (int i=0; i<n; i++) {
                final int index=i;
                GalMenu.Button option=menu.buttons.get(i);
                int x=left+10+(i%columns)*cell;
                int y=top+header+(i/columns)*row;
                tiles.add(addRenderableWidget(Button.builder(Component.literal(option.label), b -> choose(index))
                    .bounds(x,y,cell-6,row-5).build()));
            }
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            this.extractBackground(graphics, mouseX, mouseY, delta);
            if (view != null) {
                view.render(width, height, mouseX, mouseY, new GalCanvas.Painter() {
                    public void fill(int x, int y, int w, int h, int color) {
                        graphics.fill(x, y, x + w, y + h, color);
                    }

                    public void icon(int button, int x, int y, int size) {
                        Identifier icon = textures.get(button);
                        if (icon != null) {
                            image(graphics, icon, x, y, size, size);
                        } else {
                            fill(x, y, size, size, 0xff8da8bf);
                            if (size >= 4) fill(x + 1, y + 1, size - 2, size - 2, 0xff28415e);
                            if (size >= 12) graphics.centeredText(font, "?", x + size / 2, y + (size - 8) / 2, 0xffffffff);
                        }
                    }

                    public void label(int button, int centerX, int y) {
                        String text = button >= 0 ? menu.buttons.get(button).label : button == -1 ? menu.title : menu.content;
                        // The header reserves a sidebar title and a 100px action at its ends.
                        int space = button == -2 ? width - Math.min(100, width / 4) - 108
                                : 2 * Math.min(centerX, width - centerX) - 8;
                        if (space <= 0) return;
                        String line = font.plainSubstrByWidth(text, space);
                        graphics.centeredText(font, line, centerX, y, button == -2 ? 0xffbad4ee : 0xffffffff);
                    }
                });
                return;
            }
            int right=left+panelWidth, bottom=tiles.get(tiles.size()-1).getY()+row+5;
            graphics.fill(0,0,width,height,0x88051122);
            if (panel!=null) image(graphics,panel,left,top,panelWidth,bottom-top);
            else {
            graphics.fill(left-1,top-1,right+1,bottom+1,0xff355373);
            graphics.fill(left,top,right,bottom,0xff102039);
            graphics.fill(left+10,top,left+48,top+2,0xff56e0c4);
            graphics.fill(right-19,top+12,right-16,top+15,0xff56e0c4);
            graphics.fill(right-13,top+12,right-10,top+15,0xff53799e);
            }
            if(banner!=null) image(graphics,banner,left+2,top+2,panelWidth-4,tiles.get(0).getY()-top-5);
            int textY=top+(banner==null?10:15);
            graphics.centeredText(font,font.plainSubstrByWidth(menu.title,panelWidth-46),width/2,textY,0xfff3f9ff);
            int first = 0;
            if (hint.size() > visibleLines) {
                int pages = (hint.size() + visibleLines - 1) / visibleLines;
                first = (int)((System.nanoTime() / 5000000000L) % pages) * visibleLines;
            }
            for(int i=0;i<visibleLines && i+first<hint.size();i++)
                graphics.centeredText(font,hint.get(i+first),width/2,textY+14+10*i,0xffb6cde7);
            for(int i=0;i<tiles.size();i++) {
                Button tile=tiles.get(i);
                int x=tile.getX(), y=tile.getY(), w=cell-6, h=row-5;
                boolean hot=tile.isFocused() || tile.isMouseOver(mouseX,mouseY);
                Identifier face=hot?hover:card;
                if(face!=null) image(graphics,face,x,y,w,h);
                else {
                graphics.fill(x,y,x+w,y+h,hot?0xff56e0c4:0xff324e70);
                graphics.fill(x+1,y+1,x+w-1,y+h-1,hot?0xff18434c:0xff1a3050);
                }
                int size=Math.min(22,Math.min(h-4,w/4));
                Identifier icon=textures.get(i);
                String label=menu.buttons.get(i).label;
                boolean draw=icon!=null && size>=12 && w>=font.width(label)+size+12;
                if(draw) graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,icon,x+5,y+(h-size)/2,0f,0f,size,size,size,size);
                int offset=draw?size+4:0;
                int ink=hot?0xffadffed:0xfff1f6ff;
                int space=w-offset-4;
                int center=x+(w+offset)/2;
                String line=font.plainSubstrByWidth(label,space);
                if (line.length()<label.length() && h>=20) {
                    graphics.centeredText(font,line,center,y+(h-18)/2,ink);
                    graphics.centeredText(font,font.plainSubstrByWidth(label.substring(line.length()),space),center,y+(h-18)/2+10,ink);
                } else {
                    graphics.centeredText(font,line,center,y+(h-8)/2,ink);
                }
            }
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
            if (view == null) return super.mouseClicked(click, twice);
            if (click.button() != 0) return false;
            view.press(click.x(), click.y());
            return true;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
            if (view == null) return super.mouseDragged(click, dx, dy);
            if (click.button() != 0) return false;
            view.drag(click.x(), click.y());
            return true;
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent click) {
            if (view == null) return super.mouseReleased(click);
            if (click.button() != 0) return false;
            int index = view.release(click.x(), click.y());
            if (index >= 0 && index < menu.buttons.size()) choose(index);
            return true;
        }

        @Override
        public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
            if (view == null) return super.mouseScrolled(x, y, horizontal, vertical);
            view.scroll(x, y, vertical);
            return true;
        }

        @Override
        public void onClose() {
            choose(GalMenu.CLOSED);
        }

        @Override
        public void removed() {
            reply(GalMenu.CLOSED);
            super.removed();
        }

        private void choose(int result) {
            reply(result);
            client.gui.setScreen(null);
        }

        private void reply(int result) {
            if (!replied) {
                replied = true;
                if (client.getConnection() != null) {
                    GAL.sendEvent(client, "mastergal:menu_result", GalMenu.encodeResult(menuId, result));
                }
            }
        }
    }

    private void receiveGal(Minecraft client, byte[] bytes) {
        if (Arrays.equals(bytes, RESET)) {
            resetSession(client);
        } else {
            GAL.receive(client, bytes);
        }
    }

    // Typed payload transport. The build uses the raw-channel implementation on 1.20–1.20.4.
    private void registerTransport() {
        PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payload.TYPE, Payload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(GalPayload.TYPE, GalPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(GalPayload.TYPE, GalPayload.CODEC);
        PayloadTypeRegistry.clientboundConfiguration().register(GalPayload.TYPE, GalPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (payload, context) -> receiveProbe(payload.bytes()));
        ClientPlayNetworking.registerGlobalReceiver(GalPayload.TYPE,
                (payload, context) -> receiveGal(context.client(), payload.bytes()));
        ClientConfigurationNetworking.registerGlobalReceiver(GalPayload.TYPE, (payload, context) -> {
            if (Arrays.equals(payload.bytes(), RESET)) {
                Minecraft client = Minecraft.getInstance();
                client.execute(() -> resetSession(client));
            }
        });
    }

    private static boolean canSendGal() {
        return ClientPlayNetworking.canSend(GalPayload.TYPE);
    }

    private static boolean canSendProbe() {
        return ClientPlayNetworking.canSend(Payload.TYPE);
    }

    private static void sendGal(byte[] bytes) {
        ClientPlayNetworking.send(new GalPayload(bytes));
    }

    private static void sendProbe(byte[] bytes) {
        ClientPlayNetworking.send(new Payload(bytes));
    }

    private static byte[] readPayload(FriendlyByteBuf buffer, int maximum) {
        if (buffer.readableBytes() > maximum) {
            buffer.skipBytes(buffer.readableBytes());
            return new byte[0];
        }
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }

    private record GalPayload(byte[] bytes) implements CustomPacketPayload {
        static final Type<GalPayload> TYPE = new Type<>(Identifier.parse(GalPacket.CLIENT_CHANNEL));
        static final StreamCodec<FriendlyByteBuf, GalPayload> CODEC =
                StreamCodec.of((buffer, payload) -> buffer.writeBytes(payload.bytes()),
                        buffer -> new GalPayload(readPayload(buffer, GalPacket.MAX_FRAME)));

        @Override
        public Type<GalPayload> type() {
            return TYPE;
        }
    }

    private record Payload(byte[] bytes) implements CustomPacketPayload {
        static final Type<Payload> TYPE = new Type<>(Identifier.parse(ProbeFrame.CLIENT_CHANNEL));
        static final StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC =
                StreamCodec.of((buffer, payload) -> buffer.writeBytes(payload.bytes()),
                        buffer -> new Payload(readPayload(buffer, ProbeFrame.MAX_BYTES)));

        @Override
        public Type<Payload> type() {
            return TYPE;
        }
    }
}
