package top.luotiany1.mcqq.crossplay;

import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.event.EventNetworkChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** TODO Verify the Forge 47.x transport on adjacent versions before expanding the manifest. */
final class ForgeMidClient implements ForgeClient {
    private static final Logger LOG = LoggerFactory.getLogger("ForgeMaster");
    private static final ResourceLocation CHANNEL = new ResourceLocation(GalPacket.CLIENT_CHANNEL);
    private static final long HELLO_INTERVAL = TimeUnit.SECONDS.toNanos(2);

    private final GalEndpoint<Minecraft> gal = new GalEndpoint<>(true, (client, bytes) -> {
        if (this.connection != null && this.connection.isConnected()) {
            this.connection.send(new ServerboundCustomPayloadPacket(CHANNEL,
                    new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes))));
        }
    }, failure -> LOG.warn("MasterGAL handler failed", failure));
    private final GalEventApi<Minecraft> events = new GalEventApi<>(gal);
    private final List<Consumer<Minecraft>> sessionClosed = new ArrayList<>();
    private EventNetworkChannel transport;
    private Connection connection;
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
        gal.onEvent("mastergal:canvas_open", (client, payload) -> {
            GalMenu.Frame frame = GalMenu.decode(payload);
            if (frame != null && frame.menu != null && frame.menu.canvas != null) client.setScreen(new CanvasScreen(frame));
        });
        gal.onRequest("mastergal:client_info", (client, bytes) ->
                SharedConstants.getCurrentVersion().getName().getBytes(StandardCharsets.UTF_8));
        gal.onEvent("mastergal:notice", (client, bytes) -> {
            if (client.player != null) {
                client.player.displayClientMessage(Component.literal(
                        "收到 Spigot 事件，当前世界：" + new String(bytes, StandardCharsets.UTF_8)), false);
            }
        });
        MinecraftForge.EVENT_BUS.addListener(this::tick);
    }

    private void receive(NetworkEvent event) {
        NetworkEvent.Context context = event.getSource().get();
        FriendlyByteBuf buffer = event.getPayload();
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
            } else if (transport.isRemotePresent(connection)) {
                gal.receive(client, bytes);
            }
        });
    }

    private void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        ClientPacketListener handler = client.getConnection();
        Connection active = handler == null ? null : handler.getConnection();
        if (active != null && !active.isConnected()) {
            active = null;
        }
        if (connection != active) {
            connection = active;
            closeSession(client);
        }
        boolean advertised = active != null && transport.isRemotePresent(active);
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

    private final class CanvasScreen extends Screen {
        private final GalMenu.Frame frame;
        private final GalCanvas.View view;
        private final List<ResourceLocation> icons = new ArrayList<>();
        private int result = GalMenu.CLOSED;

        CanvasScreen(GalMenu.Frame frame) {
            super(Component.literal(frame.menu.title));
            this.frame = frame;
            this.view = new GalCanvas.View(frame.menu.canvas);
        }

        @Override protected void init() {
            icons.clear();
            for (GalMenu.Button option : frame.menu.buttons) {
                String path = option.texture;
                ResourceLocation id = path.isEmpty() ? null : new ResourceLocation(path.endsWith(".png") ? path : path + ".png");
                icons.add(id != null && minecraft.getResourceManager().getResource(id).isPresent() ? id : null);
            }
        }

        @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            renderBackground(graphics);
            view.render(width, height, mouseX, mouseY, new ForgeCanvas(frame.menu, width) {
                public void fill(int x, int y, int w, int h, int color) {
                    graphics.fill(x, y, x + w, y + h, color);
                }
                boolean image(int index, int x, int y, int size) {
                    ResourceLocation icon = icons.get(index);
                    if (icon == null) return false;
                    graphics.blit(icon, x, y, 0F, 0F, size, size, size, size);
                    return true;
                }
                void text(String value, int x, int y, int limit, int color) {
                    graphics.drawCenteredString(font, font.plainSubstrByWidth(value, limit), x, y, color);
                }
            });
        }

        @Override public boolean mouseClicked(double x, double y, int button) {
            if (button == 0) view.press(x, y);
            return button == 0;
        }
        @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
            if (button == 0) view.drag(x, y);
            return button == 0;
        }
        @Override public boolean mouseReleased(double x, double y, int button) {
            if (button != 0) return false;
            int index = view.release(x, y);
            if (index >= 0 && index < frame.menu.buttons.size()) {
                result = index;
                onClose();
            }
            return true;
        }
        @Override public boolean mouseScrolled(double x, double y, double dy) {
            view.scroll(x, y, dy);
            return true;
        }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void removed() {
            if (gal.isReady(minecraft)) gal.sendEvent(minecraft, "mastergal:menu_result", GalMenu.encodeResult(frame.id, result));
            super.removed();
        }
    }

    private void closeSession(Minecraft client) {
        boolean ready = gal.isReady(client);
        lastHello = 0;
        gal.close(client);
        if (client.screen instanceof CanvasScreen) client.setScreen(null);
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
