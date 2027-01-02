package top.luotiany1.mcqq;

import dev.aura.bungeechat.api.enums.ChannelType;

public final class PublicChannelTest {
    public static void main(String[] args) {
        for (ChannelType channel : ChannelType.values()) {
            assert ChatBridge.publicChannel(channel, () -> true, () -> false) == (channel == ChannelType.LOCAL);
            assert ChatBridge.publicChannel(channel, () -> false, () -> true) == (channel == ChannelType.GLOBAL);
            assert !ChatBridge.publicChannel(channel, () -> false, () -> false);
        }
    }
}
