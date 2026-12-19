package top.luotiany1.mcqq.crossplay;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;

/** Shared implementation called by each loader's registered HUD hook. */
public final class GalDisplay {
    private final GalTrust<Minecraft> trust;
    private Prompt screen;
    private BookViewScreen preview;
    private long session;
    private boolean held, queued;

    public GalDisplay(GalApi<Minecraft> api) {
        trust = new GalTrust<>(api);
        api.onReady(client -> {
            reset(client);
            if (client.getCurrentServer() != null)
                trust.begin(client, client.getCurrentServer().ip,
                        client.gameDirectory.toPath().resolve("config/mastergal-display.properties"));
        });
    }
    public void reset(Minecraft client) {
        session++;
        trust.clear();
        boolean open = screen != null && (client.gui.screen() == screen ||
                preview != null && client.gui.screen() == preview);
        screen = null;
        preview = null;
        if (open) client.gui.setScreen(null);
        held = false;
    }
    public void render(GuiGraphicsExtractor g) {
        Minecraft client = Minecraft.getInstance();
        if (!trust.hasOffers() || client.player == null) return;
        if (client.getCurrentServer() == null || !trust.address().equals(client.getCurrentServer().ip)) {
            reset(client);
            return;
        }
        boolean key = down(client, 297) && (down(client, 341) || down(client, 345));
        boolean manage = key && !held;
        held = key;
        String batch = trust.batchOffer();
        String offer = batch != null ? batch : trust.pending();
        if (!queued && (offer != null || manage) && client.gui.screen() == null) {
            queued = true;
            long expected = session;
            client.schedule(() -> {
                queued = false;
                if (expected == session && trust.hasOffers() && client.gui.screen() == null
                        && Objects.equals(batch, trust.batchOffer())
                        && (batch != null || Objects.equals(offer, trust.pending()))) {
                    screen = new Prompt(offer, batch != null);
                    client.gui.setScreen(screen);
                }
            });
        }
        final int[] y = {12};
        trust.draw((label, rgb, value, max) -> {
            String text = label + "  " + value + " / " + max;
            int width = Math.min(170, g.guiWidth() - 24);
            if (width < 60) return;
            int color = 0xFF000000 | rgb;
            g.fill(8, y[0] - 4, width + 16, y[0] + 16, 0xCC101D2B);
            g.fill(12, y[0] + 10, 12 + width, y[0] + 12, 0xFF34485B);
            g.fill(12, y[0] + 10, 12 + width * value / max, y[0] + 12, color);
            g.centeredText(client.font, client.font.plainSubstrByWidth(text, width), 12 + width / 2, y[0], color);
            y[0] += 23;
        });
    }

    // 26.3 removed the Window argument. Resolve the local input API once.
    private static final MethodHandle KEY = resolveKey();
    private static MethodHandle resolveKey() {
        try {
            try {
                return MethodHandles.publicLookup().findStatic(InputConstants.class, "isKeyDown",
                        MethodType.methodType(boolean.class, Window.class, int.class));
            } catch (NoSuchMethodException newer) {
                MethodHandle key = MethodHandles.publicLookup().findStatic(InputConstants.class, "isKeyDown",
                        MethodType.methodType(boolean.class, int.class));
                return MethodHandles.dropArguments(key, 0, Window.class);
            }
        } catch (ReflectiveOperationException unavailable) { return null; }
    }
    private static boolean down(Minecraft game, int key) {
        if (KEY == null) return false;
        try { return (boolean) KEY.invokeExact(game.getWindow(), key); }
        catch (Throwable unavailable) { return false; }
    }
    private final class Prompt extends GalScreen {
        private final String offer;
        private final ClientPacketListener connection;
        private final List<String> classes;
        private int index;
        private boolean answered;
        Prompt(String offer, boolean batch) {
            super(Component.literal(offer == null ? "管理服务器扩展" :
                    batch ? "是否允许整批显示扩展？" : "是否信任此服务器的显示扩展？"));
            this.offer = offer;
            connection = Minecraft.getInstance().getConnection();
            classes = batch ? List.copyOf(trust.batchClasses(offer)) : null;
        }
        @Override protected void init() {
            int x = width / 2, y = height / 2 + 12;
            if (classes != null) {
                y += 23;
                addRenderableWidget(Button.builder(Component.literal("上一个"), b -> index = Math.max(0, index - 1))
                        .bounds(x - 108, y - 41, 58, 20).build());
                addRenderableWidget(Button.builder(Component.literal("书本预览"), b -> openBook())
                        .bounds(x - 46, y - 41, 92, 20).build());
                addRenderableWidget(Button.builder(Component.literal("下一个"), b -> index = Math.min(classes.size() - 1, index + 1))
                        .bounds(x + 50, y - 41, 58, 20).build());
            }
            if (offer == null) {
                addRenderableWidget(Button.builder(Component.literal("撤销权限并清除记录"), b -> {
                    if (current()) finish(trust.revoke());
                })
                        .bounds(x - 85, y, 170, 20).build());
                addRenderableWidget(Button.builder(Component.literal("保留"), b -> {
                    if (current()) finish(true);
                })
                        .bounds(x - 85, y + 24, 170, 20).build());
            } else {
                addRenderableWidget(Button.builder(Component.literal("拒绝"), b -> choose(false, classes == null))
                        .bounds(x - 108, y, 68, 20).build());
                addRenderableWidget(Button.builder(Component.literal("仅本次"), b -> choose(true, false))
                        .bounds(x - 34, y, 68, 20).build());
                addRenderableWidget(Button.builder(Component.literal("记住信任"), b -> choose(true, true))
                        .bounds(x + 40, y, 68, 20).build());
            }
        }
        private boolean current() {
            return this == screen && !answered && connection != null && minecraft.getConnection() == connection
                    && minecraft.getCurrentServer() != null
                    && Objects.equals(trust.address(), minecraft.getCurrentServer().ip)
                    && (offer == null || offer.equals(classes == null ? trust.pending() : trust.batchOffer()));
        }
        @Override public void tick() {
            super.tick();
            if (!current() && minecraft.gui.screen() == this) minecraft.gui.setScreen(null);
        }
        private boolean decide(boolean yes, boolean save) {
            return classes == null ? trust.decide(offer, yes, save) : trust.decideBatch(offer, yes, save);
        }
        private void choose(boolean yes, boolean save) {
            if (current() && preview == null && (!yes || classes == null || !classes.isEmpty()))
                finish(decide(yes, save));
        }
        private void openBook() {
            if (!current() || classes.isEmpty() || preview != null) return;
            String text = trust.address() + "\n" + classes.get(index) + "\n\n" + trust.batchListing(offer, index);
            List<Component> pages = new ArrayList<>();
            List<String> lines = new ArrayList<>();
            // Vanilla's page area is 114 x 128. Use literal text only, without click actions.
            for (String line : text.replace('\u00a7', '?').split("\\R", -1)) {
                do {
                    String part = font.plainSubstrByWidth(line, 108);
                    if (part.isEmpty() && !line.isEmpty()) part = line.substring(0, line.offsetByCodePoints(0, 1));
                    lines.add(part);
                    line = line.substring(part.length());
                    if (lines.size() == 13) {
                        pages.add(Component.literal(String.join("\n", lines)));
                        lines.clear();
                    }
                } while (!line.isEmpty());
            }
            if (!lines.isEmpty()) pages.add(Component.literal(String.join("\n", lines)));
            preview = new BookViewScreen(new BookViewScreen.BookAccess(pages)) {
                @Override public boolean isPauseScreen() { return false; }
                @Override public void tick() {
                    super.tick();
                    if (!current() && minecraft.gui.screen() == this) minecraft.gui.setScreen(null);
                }
                @Override public void onClose() {
                    if (this != preview) return;
                    preview = null;
                    if (current()) minecraft.gui.setScreen(Prompt.this);
                    else minecraft.gui.setScreen(null);
                }
                @Override public void removed() {
                    if (this == preview) {
                        preview = null;
                        abandon();
                    }
                    super.removed();
                }
            };
            minecraft.gui.setScreen(preview);
        }
        private void finish(boolean saved) {
            answered = true;
            if (!saved && minecraft.player != null) minecraft.player.sendSystemMessage(
                    Component.literal("MasterGAL 无法保存权限变更，本次选择仅对当前会话有效。"));
            minecraft.gui.setScreen(null);
        }
        private void abandon() {
            if (this == screen) {
                if (current() && offer != null) decide(false, false);
                screen = null;
            }
        }
        @Override public void removed() {
            if (preview == null) abandon();
            super.removed();
        }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void drawContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
            super.drawContents(g, mx, my, delta);
            int x = width / 2, y = height / 2;
            if (classes != null) {
                String hash = offer.substring(offer.length() - 64);
                String name = classes.isEmpty() ? "" : classes.get(index);
                String label = "类 " + (index + 1) + " / " + classes.size() + "  " + name;
                g.centeredText(font, title, x, y - 89, 0xFFFFFFFF);
                g.centeredText(font, font.plainSubstrByWidth(trust.address(), width - 20), x, y - 75, 0xFF8BDBE9);
                g.centeredText(font, "SHA-256", x, y - 60, 0xFFCCCCCC);
                g.centeredText(font, hash.substring(0, 32), x, y - 49, 0xFFCCCCCC);
                g.centeredText(font, hash.substring(32), x, y - 38, 0xFFCCCCCC);
                g.centeredText(font, font.plainSubstrByWidth(label, width - 20), x, y - 22, 0xFFFFFFFF);
                g.centeredText(font, "仅限受限显示指令，拒绝仍可游玩", x, y + 20, 0xFFF6D79A);
                g.centeredText(font, "Ctrl + F8 管理此服务器的授权", x, y + 64, 0xFFAABBCD);
                return;
            }
            g.centeredText(font, title, x, y - 75, 0xFFFFFFFF);
            g.centeredText(font, font.plainSubstrByWidth(trust.address(), width - 20), x, y - 59, 0xFF8BDBE9);
            if (offer != null) {
                int at = offer.indexOf('|');
                g.centeredText(font, font.plainSubstrByWidth(offer.substring(0, at), width - 20), x, y - 44, 0xFFFFFFFF);
                g.centeredText(font, "SHA-256  " + offer.substring(at + 1, at + 17), x, y - 31, 0xFFCCCCCC);
            }
            g.centeredText(font, "仅允许显示文字和进度条，拒绝仍可游玩", x, y - 12, 0xFFF6D79A);
            g.centeredText(font, "Ctrl + F8 管理此服务器的授权", x, y + 53, 0xFFAABBCD);
        }
    }
}
