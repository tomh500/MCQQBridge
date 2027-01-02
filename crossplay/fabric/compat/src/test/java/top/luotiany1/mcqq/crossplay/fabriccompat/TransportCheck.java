package top.luotiany1.mcqq.crossplay.fabriccompat;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.Arrays;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import top.luotiany1.mcqq.crossplay.GalApi;
import top.luotiany1.mcqq.crossplay.GalEventApi;

public final class TransportCheck {
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); }
    public static void main(String[] args) {
        FabricClientBasic1194.initialize();
        check(FabricClientBasic1194.api() instanceof GalApi, "original public GalApi identity");
        check(FabricClientBasic1194.events() instanceof GalEventApi, "original public GalEventApi identity");
        check(ClientPlayNetworking.getGlobalReceivers().contains(FabricClientBasic1194.CHANNEL),
                "actual Fabric API global raw receiver registration");
        byte[] frame = GalPacket.reset();
        FriendlyByteBuf buffer = FabricClientBasic1194.writePayload(frame);
        try {
            check(buffer.readableBytes() == frame.length, "raw transport has no extra VarInt length");
            check(Arrays.equals(FabricClientBasic1194.readPayload(buffer), frame), "actual Minecraft buffer round trip");
        } finally { buffer.release(); }
        buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeZero(GalPacket.MAX_FRAME + 1);
            try { FabricClientBasic1194.readPayload(buffer); throw new AssertionError("oversized inbound frame accepted"); }
            catch (DecoderException expected) {}
        } finally { buffer.release(); }
        try { FabricClientBasic1194.writePayload(new byte[GalPacket.MAX_FRAME + 1]); throw new AssertionError("oversized outbound frame accepted"); }
        catch (IllegalArgumentException expected) {}
        try { FabricClientBasic1194.initialize(); throw new AssertionError("duplicate initializer accepted"); }
        catch (IllegalStateException expected) {}
        check(ClientPlayNetworking.unregisterGlobalReceiver(FabricClientBasic1194.CHANNEL) != null, "remove fixture receiver");
        System.out.println("PASS Fabric 1.19.4 actual initializer and raw channel registration: original API identity, no extra length prefix, buffer limits");
    }
}
