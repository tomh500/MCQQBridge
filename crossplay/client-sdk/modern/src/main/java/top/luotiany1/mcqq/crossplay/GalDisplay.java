package top.luotiany1.mcqq.crossplay;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Shared implementation called by each loader's registered HUD hook. */
public final class GalDisplay {
    private final GalTrust<Minecraft> trust;
    private Prompt screen;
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
        trust.clear();
        if (screen != null && client.gui.screen() == screen) client.gui.setScreen(null);
        screen = null;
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
        String offer = trust.pending();
        if (!queued && (offer != null || manage) && client.gui.screen() == null) {
            queued = true;
            client.schedule(() -> {
                queued = false;
                if (trust.hasOffers() && client.gui.screen() == null
                        && java.util.Objects.equals(offer, trust.pending())) {
                    screen = new Prompt(offer);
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
    private final class Prompt extends Screen {
        private final String offer;
        private boolean answered;
        Prompt(String offer) {
            super(Component.literal(offer == null ? "管理服务器扩展" : "是否信任此服务器的显示扩展？"));
            this.offer = offer;
        }
        @Override protected void init() {
            int x = width / 2, y = height / 2 + 12;
            if (offer == null) {
                addRenderableWidget(Button.builder(Component.literal("撤销权限并清除记录"), b -> finish(trust.revoke()))
                        .bounds(x - 85, y, 170, 20).build());
                addRenderableWidget(Button.builder(Component.literal("保留"), b -> finish(true))
                        .bounds(x - 85, y + 24, 170, 20).build());
            } else {
                addRenderableWidget(Button.builder(Component.literal("拒绝"), b -> choose(false, true))
                        .bounds(x - 108, y, 68, 20).build());
                addRenderableWidget(Button.builder(Component.literal("仅本次"), b -> choose(true, false))
                        .bounds(x - 34, y, 68, 20).build());
                addRenderableWidget(Button.builder(Component.literal("记住信任"), b -> choose(true, true))
                        .bounds(x + 40, y, 68, 20).build());
            }
        }
        private void choose(boolean yes, boolean save) {
            if (this == screen && !answered) finish(trust.decide(offer, yes, save));
        }
        private void finish(boolean saved) {
            answered = true;
            if (!saved && minecraft.player != null) minecraft.player.sendSystemMessage(
                    Component.literal("MasterGAL 无法保存权限变更，本次选择仅对当前会话有效。"));
            minecraft.gui.setScreen(null);
        }
        @Override public void removed() {
            if (this == screen) {
                screen = null;
                if (!answered && offer != null) trust.decide(offer, false, false);
            }
            super.removed();
        }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
            super.extractRenderState(g, mx, my, delta);
            int x = width / 2, y = height / 2;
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
