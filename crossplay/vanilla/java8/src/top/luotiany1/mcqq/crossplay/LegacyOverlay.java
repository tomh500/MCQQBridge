package top.luotiany1.mcqq.crossplay;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.GlStateManager;

/** Java 8 game-thread UI for the same bounded JSON display protocol. */
final class LegacyOverlay {
    static final class Item {
        final String type, id, text; final int x, y, width, height, rgb; final double value, maximum;
        Item(JsonObject row) {
            type = text(row, "type", "text"); id = text(row, "id", ""); text = text(row, "text", "");
            if (!Arrays.asList("text", "button", "progress").contains(type) || text.length() > 2048) throw new IllegalArgumentException("Unsupported control");
            x = number(row, "x", 0, 0, 2048); y = number(row, "y", 0, 0, 2048);
            width = number(row, "width", 160, 1, 2048); height = number(row, "height", 20, 1, 2048);
            rgb = number(row, "rgb", 0xffffff, 0, 0xffffff); value = decimal(row, "value", 0); maximum = decimal(row, "maximum", 1);
        }
    }
    static final class Model {
        final String id, title; final int width, height, ttl; final boolean interactive; final List<Item> items;
        Model(JsonObject json) {
            id = text(json, "id", ""); title = text(json, "title", "VanillaMaster");
            if (id.isEmpty() || id.length() > 256) throw new IllegalArgumentException("Invalid panel id");
            width = number(json, "width", 640, 1, 2048); height = number(json, "height", 480, 1, 2048);
            ttl = number(json, "ttl_ms", 5000, 100, 30000);
            interactive = !json.has("interactive") || json.get("interactive").getAsBoolean();
            List<Item> result = new ArrayList<>();
            if (json.has("items")) for (JsonElement row : json.getAsJsonArray("items")) {
                if (result.size() >= 128) throw new IllegalArgumentException("Too many controls"); result.add(new Item(row.getAsJsonObject()));
            }
            items = Collections.unmodifiableList(result);
        }
    }
    private static final ArrayDeque<byte[]> replies = new ArrayDeque<>();
    private static Model model;
    private static Panel screen;
    private static long expires;
    private static String dismissed = "";
    private static boolean manual;
    static Model parse(byte[] bytes) {
        if (bytes.length > 16384) throw new IllegalArgumentException("UI too large");
        return new Model(new JsonParser().parse(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject());
    }
    private static String text(JsonObject value, String key, String fallback) { return value.has(key) ? value.get(key).getAsString() : fallback; }
    private static int number(JsonObject value, String key, int fallback, int min, int max) {
        int result = value.has(key) ? value.get(key).getAsInt() : fallback;
        if (result < min || result > max) throw new IllegalArgumentException("Invalid UI geometry"); return result;
    }
    private static double decimal(JsonObject value, String key, double fallback) {
        double result = value.has(key) ? value.get(key).getAsDouble() : fallback;
        if (Double.isInfinite(result) || Double.isNaN(result)) throw new IllegalArgumentException("Invalid value"); return result;
    }
    static void send(byte[] bytes) {
        try {
            Model next = parse(bytes); boolean changed = model == null || !model.id.equals(next.id);
            if (changed) { dismissed = ""; manual = false; }
            model = next; expires = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(next.ttl);
            Minecraft client = Minecraft.getMinecraft();
            if ((next.interactive || manual) && !dismissed.equals(next.id)) {
                if (screen == null || client.currentScreen != screen) { screen = new Panel(client.currentScreen); client.displayGuiScreen(screen); }
                else screen.initGui();
            } else closeScreen();
        } catch (RuntimeException invalid) { System.err.println("[VanillaMaster] Invalid or unsupported legacy Java UI model"); }
    }
    static byte[] poll() { return replies.poll(); }
    static void tick() { if (model != null && System.nanoTime() - expires >= 0) close(); }
    static void open() {
        if (model == null) return; manual = true; dismissed = "";
        Minecraft client = Minecraft.getMinecraft();
        if (screen == null || client.currentScreen != screen) { screen = new Panel(client.currentScreen); client.displayGuiScreen(screen); }
    }
    static void close() { closeScreen(); model = null; replies.clear(); dismissed = ""; manual = false; }
    private static void closeScreen() {
        if (screen != null && Minecraft.getMinecraft().currentScreen == screen) Minecraft.getMinecraft().displayGuiScreen(screen.parent);
        screen = null;
    }
    static float fit(Model panel, int width, int height) {
        return Math.max(0.01f, Math.min(1f, Math.min((float)width / panel.width, (float)height / panel.height)));
    }
    static void draw() {
        if (model == null || model.interactive || screen != null) return;
        ScaledResolution resolution = new ScaledResolution(Minecraft.getMinecraft());
        paint(8, 8, fit(model, resolution.getScaledWidth() - 16, resolution.getScaledHeight() - 16));
    }
    private static void paint(int x, int y, float scale) {
        if (model == null) return;
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate((float)x, (float)y, 0); GlStateManager.scale(scale, scale, 1);
            Gui.drawRect(0, 0, model.width, model.height, 0xb0202020);
            FontRenderer font = Minecraft.getMinecraft().fontRenderer;
            font.drawString(model.title, 12, 8, 0xffffff);
            for (Item item : model.items) {
                if (item.type.equals("button")) continue;
                if (item.type.equals("progress")) {
                    double fraction = item.maximum <= 0 ? 0 : Math.max(0, Math.min(1, item.value / item.maximum));
                    Gui.drawRect(item.x, item.y, item.x + item.width, item.y + item.height, 0xff303030);
                    Gui.drawRect(item.x, item.y, item.x + (int)(item.width * fraction), item.y + item.height, 0xff000000 | item.rgb);
                }
                font.drawString(item.text, item.x + 2, item.y + 2, 0xffffff);
            }
        } finally { GlStateManager.popMatrix(); }
    }
    private static final class Panel extends GuiScreen {
        private final GuiScreen parent;
        private String panel;
        Panel(GuiScreen parent) { this.parent = parent; }
        @Override public void initGui() {
            buttonList.clear(); if (model == null) return; panel = model.id;
            float scale = fit(model, width, height);
            int x = Math.max(0, (width - (int)(model.width * scale)) / 2), y = Math.max(0, (height - (int)(model.height * scale)) / 2);
            for (int index = 0; index < model.items.size(); index++) {
                Item item = model.items.get(index); if (!item.type.equals("button")) continue;
                buttonList.add(new GuiButton(index, x + (int)(item.x * scale), y + (int)(item.y * scale),
                        Math.max(1, (int)(item.width * scale)), Math.max(1, (int)(item.height * scale)), item.text));
            }
        }
        @Override protected void actionPerformed(GuiButton button) {
            if (model == null || !model.id.equals(panel) || replies.size() >= 64 || button.id < 0 || button.id >= model.items.size()) return;
            JsonObject reply = new JsonObject(); reply.addProperty("id", panel); reply.addProperty("control", model.items.get(button.id).id);
            replies.add(reply.toString().getBytes(StandardCharsets.UTF_8));
        }
        @Override public void drawScreen(int mouseX, int mouseY, float partialTick) {
            if (model != null) {
                float scale = fit(model, width, height);
                paint(Math.max(0, (width - (int)(model.width * scale)) / 2), Math.max(0, (height - (int)(model.height * scale)) / 2), scale);
            }
            super.drawScreen(mouseX, mouseY, partialTick);
        }
        @Override protected void keyTyped(char character, int key) throws IOException {
            if (key == 1) { if (model != null) dismissed = model.id; manual = false; closeScreen(); }
            else super.keyTyped(character, key);
        }
        @Override public boolean doesGuiPauseGame() { return false; }
    }
}
