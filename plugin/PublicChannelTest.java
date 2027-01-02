package top.luotiany1.mcqq;

import dev.aura.bungeechat.api.enums.ChannelType;

public final class PublicChannelTest {
    public static void main(String[] args) {
        String url = "https://www.bilibili.com/video/BV1AYCRzHEXg";
        String text = "[回复 测试: " + url + "]";
        net.md_5.bungee.api.chat.BaseComponent[] parts = net.md_5.bungee.api.chat.TextComponent.fromLegacyText(text);
        assert ChatBridge.repairLinks(parts);
        assert text.equals(net.md_5.bungee.api.chat.BaseComponent.toPlainText(parts));
        assert java.util.Arrays.stream(parts).anyMatch(p -> p.getClickEvent() != null && url.equals(p.getClickEvent().getValue()));
        assert !ChatBridge.repairLinks(parts);
        parts = net.md_5.bungee.api.chat.TextComponent.fromLegacyText(url + "%ZZ");
        ChatBridge.repairLinks(parts);
        for (net.md_5.bungee.api.chat.BaseComponent part : parts) assert part.getClickEvent() == null;
        ChatBridge.registerOrigin(new dev.aura.bungeechat.api.placeholder.PlaceHolder("mcqq_origin", c -> "old"));
        dev.aura.bungeechat.api.placeholder.PlaceHolder replacement =
                new dev.aura.bungeechat.api.placeholder.PlaceHolder("mcqq_origin", c -> "new");
        ChatBridge.registerOrigin(replacement);
        assert dev.aura.bungeechat.api.placeholder.PlaceHolderManager.getPlaceholderStream().filter(
                p -> p.getName().equals(replacement.getName())).findFirst().get() == replacement;
        for (ChannelType channel : ChannelType.values()) {
            assert ChatBridge.publicChannel(channel, () -> true, () -> false) == (channel == ChannelType.LOCAL);
            assert ChatBridge.publicChannel(channel, () -> false, () -> true) == (channel == ChannelType.GLOBAL);
            assert !ChatBridge.publicChannel(channel, () -> false, () -> false);
        }
    }
}
