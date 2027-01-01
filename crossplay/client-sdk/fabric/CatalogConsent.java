package top.luotiany1.mcqq.clientsdk;

import java.util.LinkedHashMap;
import java.util.SequencedMap;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import top.luotiany1.mcqq.crossplay.GalCatalogPages;

/** One local confirmation per offer. A proxy can switch backends on the same connection. */
final class CatalogConsent {
    private final GalCatalogPages pages;
    private final SequencedMap<String, Offer> queue = new LinkedHashMap<>();
    private ConfirmScreen screen;
    private Offer active;

    private record Offer(ClientPacketListener connection, String address, String namespace,
                         int bytes, Consumer<Boolean> decision) {}

    CatalogConsent(GalCatalogPages pages) {
        this.pages = pages;
    }

    void request(String namespace, int size, Consumer<Boolean> decision) {
        var client = Minecraft.getInstance();
        var server = client.getCurrentServer();
        var connection = client.getConnection();
        if (connection == null || server == null || server.ip == null || server.ip.isBlank()
                || !namespace.matches("[a-z0-9_.-]{1,32}") || size <= 0 || queue.size() >= 16) {
            decision.accept(false);
            return;
        }
        queue.put(namespace, new Offer(connection, server.ip, namespace, size, decision));
    }

    private boolean valid(Minecraft client, Offer offer) {
        var server = client.getCurrentServer();
        return queue.get(offer.namespace) == offer && client.getConnection() == offer.connection
                && server != null && offer.address.equals(server.ip) && pages.awaiting(offer.namespace);
    }

    void tick(Minecraft client) {
        if (active != null) {
            if (!valid(client, active)) dismiss(client, active);
            else if (client.gui.screen() != screen) answer(client, active, false);
            return;
        }
        if (queue.isEmpty() || client.gui.screen() != null || client.player == null) return;
        var offer = queue.firstEntry().getValue();
        if (!valid(client, offer)) {
            queue.pollFirstEntry();
            return;
        }
        active = offer;
        screen = new ConfirmScreen(yes -> answer(client, offer, yes),
                Component.literal("允许接收大型物品与配方目录？"),
                Component.literal("服务器 " + offer.address + "\n目录 " + offer.namespace
                        + "\n大小 " + offer.bytes + " 字节\n仅本次请求有效"),
                Component.literal("允许"), Component.literal("拒绝"));
        client.gui.setScreen(screen);
        screen.setDelay(10);
    }

    private void answer(Minecraft client, Offer offer, boolean allow) {
        if (active != offer) return;
        boolean current = valid(client, offer);
        boolean visible = client.gui.screen() == screen;
        dismiss(client, offer);
        if (current) offer.decision.accept(allow && visible);
    }

    private void dismiss(Minecraft client, Offer offer) {
        if (queue.get(offer.namespace) == offer) queue.remove(offer.namespace);
        active = null;
        var previous = screen;
        screen = null;
        if (client.gui.screen() == previous) client.gui.setScreen(null);
    }

    void reset(Minecraft client) {
        queue.clear();
        if (active != null) dismiss(client, active);
    }
}
