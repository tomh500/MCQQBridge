package top.luotiany1.mcqq.crossplay;

import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/** A request can only be approved from a local screen opened by /galcontent. */
public final class LegacyCatalogConsent {
    private final ArrayDeque<Request> pending = new ArrayDeque<>();
    private final LegacyCatalogPages pages;
    private Object connection;
    private String address;
    private boolean open;
    private boolean notified;

    LegacyCatalogConsent(LegacyCatalogPages pages) {
        this.pages = pages;
    }

    private static String source(Minecraft client) {
        return client.getCurrentServerData() == null ? null : client.getCurrentServerData().serverIP;
    }

    private boolean current(Minecraft client) {
        return connection != null && connection == client.getConnection() && address.equals(source(client));
    }

    void install() {
        ClientCommandHandler.instance.registerCommand(new ForgeLegacyClient.ClientCommand("galcontent", client -> open = true));
        MinecraftForge.EVENT_BUS.register(this);
    }

    void offer(String namespace, int size, Consumer<Boolean> decision) {
        Minecraft client = Minecraft.getMinecraft();
        String server = source(client);
        if (server == null || server.trim().isEmpty() || client.getConnection() == null
                || size <= 0 || pending.size() >= 16 || (!pending.isEmpty() && !current(client))) {
            decision.accept(false);
            return;
        }
        connection = client.getConnection();
        address = server;
        pending.add(new Request(namespace, size, decision));
    }

    void clear(Minecraft client) {
        open = notified = false;
        connection = address = null;
        for (Request request : pending) request.cancel();
        pending.clear();
        if (client.currentScreen instanceof Prompt) client.displayGuiScreen(null);
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || (pending.isEmpty() && !open)) return;
        Minecraft client = Minecraft.getMinecraft();
        if (client.getConnection() == null || (!pending.isEmpty() && !current(client))) {
            clear(client);
            return;
        }
        if (client.player == null) return;
        while (!pending.isEmpty() && (pending.peek().expired() || !pages.awaiting(pending.peek().namespace))) {
            Request current = pending.remove();
            current.answer(false);
            if (client.currentScreen instanceof Prompt && ((Prompt) client.currentScreen).request == current)
                client.displayGuiScreen(null);
            notified = false;
        }
        if (open) {
            open = false;
            if (pending.isEmpty()) client.player.sendMessage(new TextComponentString("没有待确认的 JEI 目录。"));
            else if (client.currentScreen == null) client.displayGuiScreen(new Prompt(pending.peek()));
        } else if (!pending.isEmpty() && !notified) {
            notified = true;
            client.player.sendMessage(new TextComponentString("服务器请求发送大型 JEI 目录，请在 120 秒内输入 /galcontent 查看并决定是否接收。"));
        }
    }

    static final class Request {
        final String namespace;
        final int size;
        final long deadline;
        private Consumer<Boolean> callback;

        Request(String namespace, int size, Consumer<Boolean> callback) {
            this(namespace, size, callback, System.nanoTime() + TimeUnit.MINUTES.toNanos(2));
        }

        Request(String namespace, int size, Consumer<Boolean> callback, long deadline) {
            this.namespace = namespace;
            this.size = size;
            this.callback = callback;
            this.deadline = deadline;
        }

        boolean expired() { return System.nanoTime() - deadline >= 0; }

        void cancel() { callback = null; }

        void answer(boolean approved) {
            Consumer<Boolean> reply = callback;
            cancel();
            if (reply != null) reply.accept(approved && !expired());
        }
    }

    private final class Prompt extends GuiScreen {
        final Request request;

        Prompt(Request request) { this.request = request; }

        @Override public void initGui() {
            buttonList.add(new GuiButton(0, width / 2 - 104, height / 2 + 28, 100, 20, "拒绝"));
            buttonList.add(new GuiButton(1, width / 2 + 4, height / 2 + 28, 100, 20, "允许本次接收"));
        }

        @Override public void drawScreen(int x, int y, float partialTicks) {
            drawDefaultBackground();
            drawCenteredString(fontRenderer, "是否接收服务器的大型 JEI 目录？", width / 2, height / 2 - 62, 0xFFFFFF);
            drawCenteredString(fontRenderer, fontRenderer.trimStringToWidth(address, width - 16, true),
                    width / 2, height / 2 - 42, 0xFFFFFF);
            drawCenteredString(fontRenderer, request.namespace, width / 2, height / 2 - 24, 0xFFDD88);
            drawCenteredString(fontRenderer, request.size + " 字节", width / 2, height / 2 - 8, 0xFFFFFF);
            drawCenteredString(fontRenderer, "目录可能增加内存占用或导致游戏卡顿。", width / 2, height / 2 + 8, 0xCCCCCC);
            super.drawScreen(x, y, partialTicks);
        }

        @Override protected void actionPerformed(GuiButton button) {
            if (mc.currentScreen != this || pending.peek() != request) return;
            boolean connected = current(mc) && mc.getConnection().getNetworkManager().isChannelOpen()
                    && pages.awaiting(request.namespace);
            try {
                request.answer(button.id == 1 && connected);
            } finally {
                if (mc.currentScreen == this) mc.displayGuiScreen(null);
            }
        }

        @Override public void onGuiClosed() {
            if (pending.remove(request)) {
                notified = false;
                request.answer(false);
            }
        }

        @Override public boolean doesGuiPauseGame() { return false; }
    }
}
