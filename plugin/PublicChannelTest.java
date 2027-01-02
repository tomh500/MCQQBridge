package top.luotiany1.mcqq;

import dev.aura.bungeechat.api.enums.ChannelType;

public final class PublicChannelTest {
    public static void main(String[] args) {
        ChatBridge.ForwardGate gate = new ChatBridge.ForwardGate();
        java.util.UUID player = java.util.UUID.randomUUID();
        assert gate.reserve(player, 10000, 0);
        assert !gate.reserve(player, 10001, 0);
        assert !gate.reserve(player, 11500, 10100);
        assert gate.reserve(player, 11600, 10100);
        assert gate.reserve(java.util.UUID.randomUUID(), 11600, 0);
        for (ChannelType channel : ChannelType.values()) {
            assert ChatBridge.publicChannel(channel, () -> true, () -> false) == (channel == ChannelType.LOCAL);
            assert ChatBridge.publicChannel(channel, () -> false, () -> true) == (channel == ChannelType.GLOBAL);
            assert !ChatBridge.publicChannel(channel, () -> false, () -> false);
        }
    }
}
