package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Declarative game-thread renderer. No URLs, executable classes or native libraries are loaded. */
final class JavaOverlay {
    private static final ArrayDeque<byte[]> replies = new ArrayDeque<>();
    private static Model model;
    private static long expires;
    private static String dismissed = "";
    private static Panel screen;
    private static boolean manual;
    record Item(String type, String id, String text, int x, int y, int width, int height,
            int rgb, double value, double maximum) {}
    record Model(String id, String title, int width, int height, boolean interactive, List<Item> items) {}

    static Model parse(byte[] bytes) {
        if (bytes.length > 16384) throw new IllegalArgumentException("UI exceeds protocol limit");
        JsonObject json = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
        String id = text(json, "id", "");
        if (id.isEmpty() || id.length() > 256) throw new IllegalArgumentException("Invalid UI id");
        var items = new java.util.ArrayList<Item>();
        if (json.has("items")) for (var element : json.getAsJsonArray("items")) {
            if (items.size() >= 128) throw new IllegalArgumentException("Too many controls");
            JsonObject row = element.getAsJsonObject();
            String type = text(row, "type", "text");
            if (!List.of("text", "button", "progress").contains(type))
                throw new IllegalArgumentException("Unsupported Java UI control");
            String label = text(row, "text", "");
            if (label.length() > 2048) throw new IllegalArgumentException("Text too long");
            items.add(new Item(type, text(row, "id", ""), label, number(row, "x", 0, 0, 2048),
                    number(row, "y", 0, 0, 2048), number(row, "width", 160, 1, 2048),
                    number(row, "height", 20, 1, 2048), number(row, "rgb", 0xffffff, 0, 0xffffff),
                    decimal(row, "value", 0), decimal(row, "maximum", 1)));
        }
        return new Model(id, text(json, "title", "VanillaMaster"), number(json, "width", 640, 1, 2048),
                number(json, "height", 480, 1, 2048), !json.has("interactive") || json.get("interactive").getAsBoolean(),
                List.copyOf(items));
    }
    private static String text(JsonObject value, String key, String fallback) {
        return value.has(key) ? value.get(key).getAsString() : fallback;
    }
    private static int number(JsonObject value, String key, int fallback, int min, int max) {
        int result = value.has(key) ? value.get(key).getAsInt() : fallback;
        if (result < min || result > max) throw new IllegalArgumentException("Invalid UI geometry");
        return result;
    }
    private static double decimal(JsonObject value, String key, double fallback) {
        double result = value.has(key) ? value.get(key).getAsDouble() : fallback;
        if (!Double.isFinite(result)) throw new IllegalArgumentException("Invalid progress value");
        return result;
    }
    static void send(byte[] bytes) {
        try {
            Model next = parse(bytes);
            JsonObject json = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            int ttl = number(json, "ttl_ms", 5000, 100, 30000);
            boolean changed = model == null || !model.id().equals(next.id());
            model = next;
            expires = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(ttl);
            if (changed) { dismissed = ""; manual = false; }
            Minecraft client = Minecraft.getInstance();
            if ((next.interactive() || manual) && !dismissed.equals(next.id())) {
                if (screen == null || client.gui.screen() != screen) {
                    screen = new Panel(client.gui.screen());
                    client.gui.setScreen(screen);
                } else screen.refresh();
            } else if (screen != null && client.gui.screen() == screen) closeScreen();
        } catch (RuntimeException invalid) {
            System.getLogger("VanillaMaster").log(System.Logger.Level.WARNING, "Unsupported or invalid Java UI model");
        }
    }
    static byte[] poll() { return replies.poll(); }
    static void tick() { if (model != null && System.nanoTime() - expires >= 0) close(); }
    static void open() {
        if (model == null) return;
        manual = true;
        dismissed = "";
        Minecraft client = Minecraft.getInstance();
        if (screen == null || client.gui.screen() != screen) {
            screen = new Panel(client.gui.screen()); client.gui.setScreen(screen);
        }
    }
    static void close() { closeScreen(); model = null; replies.clear(); dismissed = ""; manual = false; }
    private static void closeScreen() {
        if (screen != null && Minecraft.getInstance().gui.screen() == screen)
            Minecraft.getInstance().gui.setScreen(screen.parent);
        screen = null;
    }
    static void draw(Object graphics) {
        if (model == null || model.interactive() || screen != null) return;
        GuiGraphicsExtractor extractor = (GuiGraphicsExtractor) graphics;
        paint(extractor, 8, 8, false, fit(model, extractor.guiWidth() - 16, extractor.guiHeight() - 16));
    }
    static float fit(Model model, int width, int height) {
        return Math.max(0.01f, Math.min(1f, Math.min((float)width / model.width(), (float)height / model.height())));
    }
    private static void paint(GuiGraphicsExtractor graphics, int x, int y, boolean interactive, float scale) {
        if (model == null) return;
        graphics.pose().pushMatrix().translate(x, y).scale(scale, scale);
        try {
        var font = Minecraft.getInstance().font;
        graphics.fill(0, 0, model.width(), model.height(), 0xb0202020);
        graphics.text(font, model.title(), 12, 8, 0xffffffff);
        for (Item item : model.items()) {
            int left = item.x(), top = item.y();
            if (item.type().equals("button")) {
                if (interactive) {
                    graphics.fill(left, top, left + item.width(), top + item.height(), 0xff606060);
                    graphics.text(font, item.text(), left + 4, top + Math.max(2, (item.height() - 8) / 2), 0xffffffff);
                }
                continue;
            }
            if (item.type().equals("progress")) {
                double fraction = item.maximum() <= 0 ? 0 : Math.clamp(item.value() / item.maximum(), 0, 1);
                graphics.fill(left, top, left + item.width(), top + item.height(), 0xff303030);
                graphics.fill(left, top, left + (int)(item.width() * fraction), top + item.height(), 0xff000000 | item.rgb());
            }
            graphics.text(font, item.text(), left + 2, top + 2, 0xffffffff);
        }
        } finally { graphics.pose().popMatrix(); }
    }
    private static final class Panel extends Screen {
        private final Screen parent;
        Panel(Screen parent) { super(Component.literal("VanillaMaster")); this.parent = parent; }
        void refresh() { clearWidgets(); init(); }
        @Override protected void init() {
            if (model == null) return;
            float scale = fit(model, width, height);
            int x = Math.max(0, (width - (int)(model.width() * scale)) / 2);
            int y = Math.max(0, (height - (int)(model.height() * scale)) / 2);
            String panel = model.id();
            for (Item item : model.items()) if (item.type().equals("button")) {
                addRenderableWidget(Button.builder(Component.literal(item.text()), button -> {
                    if (model == null || !model.id().equals(panel) || replies.size() >= 64) return;
                    JsonObject result = new JsonObject(); result.addProperty("id", panel); result.addProperty("control", item.id());
                    replies.add(result.toString().getBytes(StandardCharsets.UTF_8));
                }).bounds(x + (int)(item.x() * scale), y + (int)(item.y() * scale),
                        Math.max(1, (int)(item.width() * scale)), Math.max(1, (int)(item.height() * scale))).build());
            }
        }
        // Both signatures are retained: 26.4 moved mouse/time state into the extractor.
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            extractRenderState(graphics);
        }
        public void extractRenderState(GuiGraphicsExtractor graphics) {
            if (model != null) {
                float scale = fit(model, width, height);
                paint(graphics, Math.max(0, (width - (int)(model.width() * scale)) / 2),
                        Math.max(0, (height - (int)(model.height() * scale)) / 2), true, scale);
            }
        }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void onClose() { if (model != null) dismissed = model.id(); manual = false; closeScreen(); }
    }
}
