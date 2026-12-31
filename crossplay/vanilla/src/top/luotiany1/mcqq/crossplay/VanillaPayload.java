package top.luotiany1.mcqq.crossplay;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

record VanillaPayload(Identifier id, byte[] bytes) implements CustomPacketPayload {
    static final Identifier GAL = Identifier.parse(GalPacket.CLIENT_CHANNEL);
    static final Identifier REGISTER = Identifier.parse("minecraft:register");

    static StreamCodec<FriendlyByteBuf, VanillaPayload> codec(Identifier id, int limit) {
        int maximum = Math.min(limit, GalPacket.MAX_FRAME);
        return StreamCodec.of((buffer, payload) -> {
            if (!payload.id.equals(id) || payload.bytes.length > maximum)
                throw new IllegalArgumentException("Invalid VanillaMaster payload");
            buffer.writeBytes(payload.bytes);
        }, buffer -> {
            if (buffer.readableBytes() > maximum)
                throw new IllegalArgumentException("VanillaMaster payload exceeds limit");
            byte[] bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            return new VanillaPayload(id, bytes);
        });
    }

    @Override public Type<VanillaPayload> type() { return new Type<>(id); }
}
