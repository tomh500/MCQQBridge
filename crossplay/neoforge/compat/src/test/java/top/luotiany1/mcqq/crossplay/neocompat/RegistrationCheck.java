package top.luotiany1.mcqq.crossplay.neocompat;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

public final class RegistrationCheck {
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); }
    @SuppressWarnings("unchecked")
    private static Map<Object, Object> registrations(String field) throws Exception {
        Field f = NetworkRegistry.class.getDeclaredField(field);
        f.setAccessible(true);
        return (Map<Object, Object>) ((Map<?, ?>) f.get(null)).get(ConnectionProtocol.PLAY);
    }
    public static void main(String[] args) throws Exception {
        NeoForgeBasicBridge.registerPayload(new RegisterPayloadHandlersEvent());
        NeoForgeBasicBridge.registerClientHandler(new RegisterClientPayloadHandlersEvent());
        Object id = NeoForgeBasicBridge.GalPayload.TYPE.id();
        check(id.toString().equals("mcqq:gal"), "channel identity");
        Object registration = registrations("PAYLOAD_REGISTRATIONS").get(id);
        check(registration != null, "actual NeoForge payload registration");
        check(Boolean.TRUE.equals(registration.getClass().getMethod("optional").invoke(registration)), "optional vanilla-server channel");
        check(registration.getClass().getMethod("version").invoke(registration).equals("1"), "protocol registration version");
        check(registrations("SERVERBOUND_HANDLERS").containsKey(id), "actual server handler");
        Object handler = registrations("CLIENTBOUND_HANDLERS").get(id);
        check(handler != null && handler.getClass().getSimpleName().equals("MainThreadPayloadHandler"), "actual client handler on main thread");
        check(NetworkRegistry.getCodec(NeoForgeBasicBridge.GalPayload.TYPE.id(), ConnectionProtocol.PLAY, PacketFlow.CLIENTBOUND) != null,
                "clientbound registered codec");
        check(NetworkRegistry.getCodec(NeoForgeBasicBridge.GalPayload.TYPE.id(), ConnectionProtocol.PLAY, PacketFlow.SERVERBOUND) != null,
                "serverbound registered codec");
        byte[] frame = GalPacket.reset();
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            NeoForgeBasicBridge.GalPayload.CODEC.encode(buffer, new NeoForgeBasicBridge.GalPayload(frame));
            check(buffer.readableBytes() == frame.length, "Bukkit raw bytes have no length prefix");
            check(Arrays.equals(NeoForgeBasicBridge.GalPayload.CODEC.decode(buffer).bytes(), frame), "raw codec round trip");
            buffer.clear(); buffer.writeZero(GalPacket.MAX_FRAME + 1);
            try { NeoForgeBasicBridge.GalPayload.CODEC.decode(buffer); throw new AssertionError("oversized frame accepted"); }
            catch (DecoderException expected) {}
        } finally { buffer.release(); }
        System.out.println("PASS NeoForge 21.11.49 actual registration: optional play bidirectional channel, main-thread client handler, codec framing and size limit");
    }
}
