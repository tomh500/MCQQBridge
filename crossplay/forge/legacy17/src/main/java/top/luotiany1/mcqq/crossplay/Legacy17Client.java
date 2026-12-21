package top.luotiany1.mcqq.crossplay;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.*;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import io.netty.buffer.Unpooled;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentLinkedQueue;
import javax.net.ssl.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.multiplayer.*;
import net.minecraft.network.NetworkManager;
import net.minecraft.util.ChatComponentText;

public final class Legacy17Client {
    static final String CHANNEL = "MCQQ|GAL17";
    private final Minecraft mc = Minecraft.getMinecraft();
    private final FMLEventChannel channel = NetworkRegistry.INSTANCE.newEventDrivenChannel(CHANNEL);
    private final GalEndpoint<Minecraft> gal = new GalEndpoint<>(true,
            (client, frame) -> channel.sendToServer(new FMLProxyPacket(Unpooled.wrappedBuffer(frame),CHANNEL)),
            error -> error.printStackTrace());
    private final GalEventApi<Minecraft> events = new GalEventApi<>(gal);
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private volatile int localPort = -1;
    private volatile Socket remote;
    private volatile ServerSocket listener;
    private volatile int generation;
    private NetworkManager connection;
    private long handshakeDeadline, lastHello;
    private boolean verifiedServer;
    private static Legacy17Client instance;

    static void start() {
        instance = new Legacy17Client();
        instance.channel.register(instance);
        FMLCommonHandler.instance().bus().register(instance);
        instance.gal.onRequest("mastergal:client_info", (client, body) -> "1.7.10".getBytes(StandardCharsets.UTF_8));
        instance.gal.onReady(client -> instance.gal.request(client, "mastergal:server_info", new byte[0])
                .whenComplete((version, error) -> {
                    if (error == null && java.util.Arrays.equals(version, "1.7.10".getBytes(StandardCharsets.UTF_8))) {
                        instance.verifiedServer = true;
                    } else if (instance.connection != null) {
                        instance.connection.closeChannel(new ChatComponentText("ForgeMaster backend verification failed"));
                    }
                }));
        instance.installMenu();
    }

    public static GalApi<Minecraft> api() { return instance.gal; }
    public static GalEventApi<Minecraft> events() { return instance.events; }

    private void installMenu() {
        try {
            Class<?> menu = Class.forName("top.luotiany1.axiom.MenuApi");
            Class<?> protocol = Class.forName("top.luotiany1.axiom.MenuApi$Protocol");
            Object adapter = java.lang.reflect.Proxy.newProxyInstance(protocol.getClassLoader(), new Class<?>[] {protocol},
                    (p, method, args) -> {
                        if ("connect".equals(method.getName())) connect((ServerData) args[0], (GuiScreen) args[1]);
                        return null;
                    });
            menu.getMethod("registerProtocol", protocol).invoke(null, adapter);
        } catch (ClassNotFoundException absent) {
            // ForgeMaster can also be used without the pack menu.
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot install group connector", failure);
        }
    }

    private void connect(ServerData selected, GuiScreen parent) {
        final String address = selected.serverIP.trim();
        final String host;
        final int port;
        int split = address.lastIndexOf(':');
        if (split > 0 && address.indexOf(':') == split) {
            host = address.substring(0, split);
            try { port = Integer.parseInt(address.substring(split + 1)); }
            catch (NumberFormatException e) {
                mc.displayGuiScreen(new GuiDisconnected(parent,"connect.failed",new ChatComponentText("无效的服务器端口")));
                return;
            }
        } else {
            host = address;
            port = Legacy17Tunnel.PORT;
        }
        closeTunnel();
        final int attempt = generation;
        mc.displayGuiScreen(new GuiScreen() {
            @Override public void updateScreen() { super.updateScreen(); }
            @Override public void drawScreen(int x, int y, float partial) {
                drawDefaultBackground();
                drawCenteredString(fontRendererObj, "正在验证圣旮旯群组服身份…", width / 2, height / 2, 0xffffff);
                super.drawScreen(x,y,partial);
            }
            @Override protected void keyTyped(char c, int key) {
                if (key == 1) { closeTunnel(); mc.displayGuiScreen(parent); }
            }
        });
        Thread worker = new Thread(() -> {
            try (InputStream cert = Legacy17Client.class.getResourceAsStream("/forgemaster/cluster-17.cer");
                    SSLSocket socket = Legacy17Tunnel.connect(Legacy17Tunnel.clientContext(cert), host, port);
                    ServerSocket local = new ServerSocket()) {
                local.bind(new InetSocketAddress("127.0.0.1",0),1);
                local.setSoTimeout(20000);
                synchronized (this) {
                    if (generation != attempt) { Legacy17Tunnel.close(socket); Legacy17Tunnel.close(local); return; }
                    remote = socket; listener = local; localPort = local.getLocalPort();
                }
                tasks.add(() -> {
                    if (generation == attempt) mc.displayGuiScreen(new GuiConnecting(parent, mc, "127.0.0.1", localPort));
                });
                try (Socket game = local.accept()) { local.close(); Legacy17Tunnel.relay(game,socket); }
            } catch (Exception failure) {
                tasks.add(() -> {
                    if (generation == attempt && connection == null) {
                        closeTunnel();
                        mc.displayGuiScreen(new GuiDisconnected(parent, "connect.failed",new ChatComponentText("群组服认证或连接失败")));
                    }
                });
            } finally {
                synchronized (this) {
                    if (generation == attempt) { Legacy17Tunnel.close(listener); Legacy17Tunnel.close(remote); }
                }
            }
        }, "ForgeMaster-17-connect");
        worker.setDaemon(true);
        worker.start();
    }

    private synchronized void closeTunnel() {
        generation++;
        localPort = -1;
        Legacy17Tunnel.close(listener);
        Legacy17Tunnel.close(remote);
        listener = null;
        remote = null;
    }

    @SubscribeEvent public void onConnect(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        if (event.isLocal) return;
        SocketAddress address = event.manager.getRemoteAddress();
        boolean verified = address instanceof InetSocketAddress && ((InetSocketAddress) address).getAddress().isLoopbackAddress()
                && ((InetSocketAddress) address).getPort() == localPort && remote != null && !remote.isClosed();
        if (!verified) {
            event.manager.closeChannel(new ChatComponentText("请通过共同旅行完成群组服身份验证"));
            return;
        }
        tasks.add(() -> { connection = event.manager; gal.close(mc); verifiedServer = false; lastHello = 0; handshakeDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10); });
    }

    @SubscribeEvent public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        tasks.add(() -> {
            if (connection == event.manager) { connection = null; gal.close(mc); closeTunnel(); }
        });
    }

    @SubscribeEvent public void onPacket(FMLNetworkEvent.ClientCustomPacketEvent event) {
        if (event.packet.payload().readableBytes() > GalPacket.MAX_FRAME) return;
        byte[] bytes = new byte[event.packet.payload().readableBytes()];
        event.packet.payload().getBytes(event.packet.payload().readerIndex(),bytes);
        tasks.add(() -> { if (connection == event.manager) gal.receive(mc,bytes); });
    }

    @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
        if(event.phase != TickEvent.Phase.END) return;
        for (Runnable task; (task = tasks.poll()) != null;) task.run();
        gal.expire();
        long now = System.nanoTime();
        if (connection != null && !verifiedServer) {
            if (now - handshakeDeadline >= 0) {
                connection.closeChannel(new ChatComponentText("ForgeMaster server verification timeout"));
            } else if (!gal.isReady(mc) && (lastHello == 0 || now - lastHello >= java.util.concurrent.TimeUnit.SECONDS.toNanos(2))) {
                lastHello = now;
                gal.begin(mc);
            }
        }
    }
}
