package top.luotiany1.mcqq.crossplay;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.*;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import io.netty.buffer.Unpooled;
import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.NetworkManager;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.util.ChatComponentText;

public final class Legacy17Server {
    private final FMLEventChannel channel = NetworkRegistry.INSTANCE.newEventDrivenChannel("MCQQ|GAL17");
    private final GalEndpoint<EntityPlayerMP> gal = new GalEndpoint<>(false,
            (player, frame) -> channel.sendTo(new FMLProxyPacket(Unpooled.wrappedBuffer(frame),"MCQQ|GAL17"),player),
            error -> error.printStackTrace());
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private static Legacy17Server instance;
    private final Map<NetworkManager, Long> waiting = new HashMap<>();

    private void confirm(EntityPlayerMP player) {
        NetworkManager manager = player.playerNetServerHandler.netManager;
        gal.request(player, "mastergal:client_info", new byte[0]).whenComplete((version, failure) -> {
            if (failure != null || !Arrays.equals(version, "1.7.10".getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
                manager.closeChannel(new ChatComponentText("ForgeMaster verification failed"));
            } else {
                waiting.remove(manager);
            }
        });
    }
    static void start() {
        instance = new Legacy17Server();
        instance.channel.register(instance);
        instance.gal.onReady(instance::confirm);
        instance.gal.onRequest("mastergal:server_info", (player, body) -> "1.7.10".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        FMLCommonHandler.instance().bus().register(instance);
    }
    public static GalApi<EntityPlayerMP> api() { return instance.gal; }
    @SubscribeEvent public void connect(FMLNetworkEvent.ServerConnectionFromClientEvent event) {
        SocketAddress address = event.manager.getRemoteAddress();
        if (!event.isLocal && (!(address instanceof InetSocketAddress) ||
                !((InetSocketAddress) address).getAddress().isLoopbackAddress()))
            event.manager.closeChannel(new ChatComponentText("ForgeMaster gateway required"));
        else if (!event.isLocal) tasks.add(() -> waiting.put(event.manager, System.nanoTime() + TimeUnit.SECONDS.toNanos(10)));
    }
    @SubscribeEvent public void receive(FMLNetworkEvent.ServerCustomPacketEvent event) {
        if (!(event.handler instanceof NetHandlerPlayServer) || event.packet.payload().readableBytes() > GalPacket.MAX_FRAME) return;
        EntityPlayerMP player = ((NetHandlerPlayServer)event.handler).playerEntity;
        byte[] frame = new byte[event.packet.payload().readableBytes()];
        event.packet.payload().getBytes(event.packet.payload().readerIndex(),frame);
        tasks.add(() -> { if (event.manager.isChannelOpen()) gal.receive(player,frame); });
    }
    @SubscribeEvent public void disconnect(FMLNetworkEvent.ServerDisconnectionFromClientEvent event) {
        if(event.handler instanceof NetHandlerPlayServer) {
            EntityPlayerMP player = ((NetHandlerPlayServer)event.handler).playerEntity;
            tasks.add(() -> { waiting.remove(event.manager); gal.close(player); });
        }
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if(event.phase != TickEvent.Phase.END) return;
        for (Runnable task; (task=tasks.poll()) != null;) task.run();
        gal.expire();
        long now = System.nanoTime();
        for (Iterator<Map.Entry<NetworkManager, Long>> it = waiting.entrySet().iterator(); it.hasNext();) {
            Map.Entry<NetworkManager, Long> entry = it.next();
            if (!entry.getKey().isChannelOpen() || now - entry.getValue() >= 0) {
                if (entry.getKey().isChannelOpen()) entry.getKey().closeChannel(new ChatComponentText("ForgeMaster verification timeout"));
                it.remove();
            }
        }
    }
}
