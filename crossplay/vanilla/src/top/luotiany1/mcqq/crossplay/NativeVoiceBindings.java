package top.luotiany1.mcqq.crossplay;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Vanilla rendering/input adapter; contains no voice protocol or UI layout rules. */
public final class NativeVoiceBindings {
    private static GalApi<Minecraft> api;
    private static KeyMapping talk;
    private static KeyMapping settings;
    private static NativeScreenAccess screen;

    static void initialize(GalApi<Minecraft> endpoint) {
        api = endpoint;
        var category = KeyMapping.Category.register(Identifier.parse("galvoice:voice"));
        talk = VanillaVoiceSupport.register(new KeyMapping("key.galvoice.push_to_talk", InputConstants.Type.MOUSE,
                inputConstant("MOUSE_BUTTON_4"), category));
        settings = VanillaVoiceSupport.register(new KeyMapping("key.galvoice.settings", inputConstant("KEY_V"), category));
    }

    static int inputConstant(String name) {
        try { return InputConstants.class.getField(name).getInt(null); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Unknown mouse button mapping", failure); }
    }

    static void tick() {
        Minecraft client = Minecraft.getInstance();
        int flags = 0;
        if (client.player != null && api.canSendEvent(client, "galvoice:upload_v1")) flags |= 1;
        if (talk.isDown()) flags |= 2;
        if (settings.consumeClick()) flags |= 4;
        while (talk.consumeClick()) { }
        if (client.gui.screen() == null) flags |= 8;
        if (client.isWindowActive()) flags |= 16;
        if (api.canSendEvent(client, "galvoice:listen_mode_v1")) flags |= 32;
        NativeVoiceCore.tick(flags, client.player == null ? "" : client.player.getUUID().toString(),
                client.player == null ? "" : client.player.getGameProfile().name());
    }

    public static boolean send(String action, byte[] payload) {
        return api.sendEvent(Minecraft.getInstance(), action, payload);
    }

    public static void openSettings() {
        Minecraft client = Minecraft.getInstance();
        if (client.gui.screen() instanceof NativeScreenAccess) return;
        try {
            String version = SharedConstants.getCurrentVersion().id().replace('.', '_');
            var type = Class.forName("top.luotiany1.galvoice.VanillaVoice" + version + "Screen");
            client.gui.setScreen((Screen) type.getConstructor(Screen.class).newInstance(client.gui.screen()));
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Native settings adapter unavailable", failure); }
    }

    public static void bindScreen(Object value) { screen = (NativeScreenAccess) value; }
    public static void unbindScreen(Object value) { if (screen == value) screen = null; }
    public static void button(Object value, String text, int x, int y, int width, int action, boolean enabled, boolean trim) {
        ((NativeScreenAccess) value).installButton(text, x, y, width, action, enabled, trim);
    }
    public static void slider(Object value, int action, int x, int y, int width, double gain) {
        ((NativeScreenAccess) value).installSlider(action, x, y, width, gain);
    }
    public static void refresh() { if (screen != null) screen.rebuild(); }
    public static void finish() { if (screen != null) screen.closeFromNative(); }
    public static void message(String key) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.sendSystemMessage(Component.translatable(key));
    }
    public static String label(String key, String argument) {
        return argument == null ? Component.translatable(key).getString() : Component.translatable(key, argument).getString();
    }
    public static int measure(String text) { return Minecraft.getInstance().font.width(text); }
    public static void fill(Object value, int x, int y, int right, int bottom, int color) {
        ((GuiGraphicsExtractor) value).fill(x, y, right, bottom, color);
    }
    public static void text(Object value, String text, int x, int y, int color) {
        ((GuiGraphicsExtractor) value).text(Minecraft.getInstance().font, text, x, y, color, false);
    }
    public static void face(Object value, String id, int x, int y, int size) {
        UUID uuid = UUID.fromString(id);
        var connection = Minecraft.getInstance().getConnection();
        var info = connection == null ? null : connection.getPlayerInfo(uuid);
        var skin = info == null ? DefaultPlayerSkin.get(uuid) : info.getSkin();
        PlayerFaceExtractor.extractRenderState((GuiGraphicsExtractor) value, skin, x, y, size);
    }
}
