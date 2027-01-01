package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;

/** Client-only 26.2+ adapter. Java 8 syntax keeps legacy Forge scanners compatible. */
final class ServerContent {
    private final Map<Identifier, StatusRow> rows = new LinkedHashMap<>();
    private final Map<String, List<Entry>> catalogs = new LinkedHashMap<>();
    private final Map<String, Offer> offers = new LinkedHashMap<>();
    private Object session = new Object();
    private ConsentScreen prompt;
    private Browser browser;
    private java.util.function.Consumer<byte[]> viewer = ignored -> {};
    void onCatalog(java.util.function.Consumer<byte[]> receiver) { viewer = receiver; }

    private static final class StatusRow {
        final Identifier full, half, empty, marker;
        final int slots, value, reserve;
        final long updated;
        StatusRow(Identifier full, Identifier half, Identifier empty, Identifier marker,
                  int slots, int value, int reserve, long updated) {
            this.full = full;
            this.half = half;
            this.empty = empty;
            this.marker = marker;
            this.slots = slots;
            this.value = value;
            this.reserve = reserve;
            this.updated = updated;
        }
    }

    private final GalDisplay display;
    private final GalCatalogPages pages = new GalCatalogPages();
    ServerContent(GalApi<Minecraft> api) {
        display = new GalDisplay(api);
        pages.register(api, this::receiveCatalog, this::offer);
        api.onEvent("mastergal:status_row_v1", (client, bytes) -> receiveRow(bytes));
        api.onReady(this::resetRows);
    }

    void reset(Minecraft client) {
        display.reset(client);
        resetRows(client);
    }
    private void resetRows(Minecraft client) {
        session = new Object();
        offers.clear();
        rows.clear();
        pages.clear();
        catalogs.clear();
        viewer.accept(null);
        Screen active = client.gui.screen();
        if (active != null && (active == browser || active == prompt)) client.gui.setScreen(null);
    }

    private static boolean validNamespace(String namespace) {
        return namespace.matches("[a-z0-9_.-]{1,32}") && !namespace.equals("minecraft")
                && !namespace.equals("mastergal");
    }

    private static final class Entry {
        final ItemStack item;
        final String label;
        final List<List<ItemStack>> slots;
        Entry(ItemStack item, String label, List<List<ItemStack>> slots) {
            this.item = item;
            this.label = label;
            this.slots = slots;
        }
    }

    private void receiveCatalog(JsonObject data) {
        String namespace = data.get("namespace").getAsString();
        offers.remove(namespace);
        if (data.get("version").getAsInt() != 1 || !validNamespace(namespace)
                || (!catalogs.containsKey(namespace) && catalogs.size() >= 16)) return;
        List<Entry> entries = new ArrayList<>();
        for (ItemStack item : stacks(namespace, data.getAsJsonArray("items"), GalCatalogPages.MAX_ITEMS)) {
            Identifier model = item.get(DataComponents.ITEM_MODEL);
            if (model == null || !model.getNamespace().equals(namespace)) return;
            entries.add(new Entry(item, "", List.of()));
        }
        JsonArray recipes = data.getAsJsonArray("recipes");
        if (recipes.size() > GalCatalogPages.MAX_RECIPES) return;
        for (com.google.gson.JsonElement value : recipes) {
            JsonObject entry = value.getAsJsonObject();
            owned(namespace, entry.get("id").getAsString());
            JsonArray slots = entry.getAsJsonArray("inputs");
            if (slots.size() > 9) return;
            List<List<ItemStack>> inputs = new ArrayList<>();
            for (com.google.gson.JsonElement slot : slots) {
                List<ItemStack> variants = stacks(namespace, slot.getAsJsonArray(), 128);
                inputs.add(variants);
            }
            entries.add(new Entry(stack(namespace, entry.getAsJsonObject("output")),
                    entry.get("label").getAsString(), inputs));
        }
        if (entries.isEmpty()) catalogs.remove(namespace);
        else catalogs.put(namespace, entries);
        if (browser != null) browser.page = 0;
        viewer.accept(data.toString().getBytes(StandardCharsets.UTF_8));
    }

    static final class Offer {
        final String address, namespace;
        final int size;
        final Object connection;
        final Consumer<Boolean> decision;

        Offer(String address, String namespace, int size, Object connection, Consumer<Boolean> decision) {
            this.address = address;
            this.namespace = namespace;
            this.size = size;
            this.connection = connection;
            this.decision = decision;
        }

        boolean current(Map<String, Offer> pending, Object connection, String address) {
            return pending.get(namespace) == this && this.connection == connection && this.address.equals(address);
        }

        void decide(Map<String, Offer> pending, Object connection, String address, boolean accept) {
            if (!current(pending, connection, address)) return;
            pending.remove(namespace);
            decision.accept(accept);
        }
    }

    private static String address(Minecraft client) {
        return client.getCurrentServer() == null ? null : client.getCurrentServer().ip;
    }

    private void offer(String namespace, int size, Consumer<Boolean> decision) {
        Minecraft client = Minecraft.getInstance();
        String source = address(client);
        prune(client);
        if (source == null || source.isBlank() || client.getConnection() == null || client.player == null
                || (!offers.containsKey(namespace) && offers.size() >= 16)) {
            decision.accept(false);
            return;
        }
        boolean notify = offers.isEmpty();
        offers.put(namespace, new Offer(source, namespace, size, client.getConnection(), decision));
        if (notify) client.player.sendSystemMessage(Component.literal(
                "有大型物品与配方目录等待确认。请在 120 秒内输入 /galcontent 查看来源和大小，选择允许或拒绝。"));
    }

    int open() {
        Minecraft client = Minecraft.getInstance();
        Object expected = session;
        Screen previous = client.gui.screen();
        // The chat screen closes after the command returns. Never replace a newly opened screen.
        client.schedule(() -> {
            if (session != expected || client.player == null || client.getConnection() == null
                    || (client.gui.screen() != null && client.gui.screen() != previous)) return;
            showNext(client);
        });
        return 1;
    }

    private void prune(Minecraft client) {
        offers.values().removeIf(o -> !o.current(offers, client.getConnection(), address(client))
                || !pages.awaiting(o.namespace));
    }

    private void showNext(Minecraft client) {
        prune(client);
        client.gui.setScreen(offers.isEmpty() ? new Browser() : new ConsentScreen(offers.values().iterator().next()));
    }

    private final class ConsentScreen extends GalScreen {
        final Offer offer;
        ConsentScreen(Offer offer) {
            super(Component.literal("是否允许加载大型物品与配方目录？"));
            this.offer = offer;
        }
        @Override protected void init() {
            prompt = this;
            int x = width / 2, y = height / 2 + 24;
            addRenderableWidget(Button.builder(Component.literal("拒绝"), b -> finish(false))
                    .bounds(x - 102, y, 98, 20).build());
            addRenderableWidget(Button.builder(Component.literal("允许本次"), b -> finish(true))
                    .bounds(x + 4, y, 98, 20).build());
            addRenderableWidget(Button.builder(Component.literal("稍后处理，查看现有目录"),
                    b -> minecraft.gui.setScreen(new Browser())).bounds(x - 102, y + 24, 204, 20).build());
        }
        @Override public void removed() {
            if (prompt == this) prompt = null;
            super.removed();
        }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void tick() {
            super.tick();
            if (minecraft.gui.screen() == this && (!pages.awaiting(offer.namespace)
                    || !offer.current(offers, minecraft.getConnection(), address(minecraft)))) {
                minecraft.gui.setScreen(new Browser());
            }
        }
        private void finish(boolean accept) {
            if (minecraft.gui.screen() != this) return;
            if (pages.awaiting(offer.namespace))
                offer.decide(offers, minecraft.getConnection(), address(minecraft), accept);
            if (minecraft.gui.screen() == this) showNext(minecraft);
        }
        @Override public void drawContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
            super.drawContents(g, mx, my, delta);
            int x = width / 2, y = height / 2;
            g.centeredText(font, title, x, y - 58, 0xFFFFFFFF);
            String source = "服务器 " + offer.address;
            if (font.width(source) > width - 16)
                source = "服务器 ..." + font.plainSubstrByWidth(offer.address, width - 70, true);
            g.centeredText(font, source, x, y - 36, 0xFFE1F7F4);
            g.centeredText(font, "目录 " + offer.namespace, x, y - 20, 0xFFE1F7F4);
            g.centeredText(font, "大小 " + offer.size + " 字节", x, y - 4, 0xFFFFDD99);
        }
    }

    private final class Browser extends GalScreen {
        int page;
        Browser() { super(Component.literal("服务器物品与配方")); }
        private int perPage() { return Math.max(1, (height - 68) / 23); }
        private int lastPage() {
            return Math.max(0, catalogs.values().stream().mapToInt(List::size).sum() - 1) / perPage();
        }
        @Override protected void init() {
            browser = this;
            addRenderableWidget(Button.builder(Component.literal("上一页"), b -> page = Math.max(0, page - 1))
                    .bounds(width / 2 - 90, height - 26, 70, 20).build());
            addRenderableWidget(Button.builder(Component.literal("下一页"), b -> page = Math.min(lastPage(), page + 1))
                    .bounds(width / 2 + 20, height - 26, 70, 20).build());
        }
        @Override public void removed() {
            if (browser == this) browser = null;
            super.removed();
        }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void drawContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
            super.drawContents(g, mx, my, delta);
            page = Math.min(page, lastPage());
            g.centeredText(font, title, width / 2, 12, 0xFFFFFFFF);
            g.centeredText(font, (page + 1) + "/" + (lastPage() + 1), width / 2, height - 20, 0xFFFFFFFF);
            if (catalogs.isEmpty()) g.centeredText(font, "当前服务器未发送目录", width / 2, 42, 0xFFAAAAAA);
            int n = -page * perPage();
            int x = Math.max(5, width / 2 - 180);
            int clock = (int) ((System.nanoTime() / 1000000000L) & 0x7fffffff);
            for (List<Entry> entries : catalogs.values()) for (Entry e : entries) {
                if (n >= perPage()) return;
                if (n++ < 0) continue;
                int y = 32 + (n - 1) * 23;
                g.item(e.item, x, y);
                String text = e.item.getHoverName().getString() + "  " + e.label;
                int start = width - x - 18 * e.slots.size();
                String visible = font.plainSubstrByWidth(text, Math.max(1, start - x - 24));
                g.centeredText(font, visible, x + 21 + font.width(visible) / 2, y + 4, 0xFFE1F7F4);
                for (List<ItemStack> choices : e.slots) {
                    if (choices.isEmpty()) {
                        start += 18;
                        continue;
                    }
                    ItemStack ingredient = choices.get(clock % choices.size());
                    g.item(ingredient, start, y);
                    if (mx >= start && mx < start + 16 && my >= y && my < y + 16)
                        g.centeredText(font, ingredient.getHoverName(), width / 2, height - 39, 0xFFFFDD99);
                    start += 18;
                }
            }
        }
    }

    private void receiveRow(byte[] payload) {
        JsonObject data = json(payload);
        Identifier row = Identifier.parse(data.get("id").getAsString());
        if (!validNamespace(row.getNamespace())) return;
        if (!data.get("visible").getAsBoolean()) {
            rows.remove(row);
            return;
        }
        if (!rows.containsKey(row) && rows.size() >= 3) {
            return;
        }
        int slots = Math.clamp(data.get("slots").getAsInt(), 1, 10);
        JsonObject sprites = data.getAsJsonObject("sprites");
        rows.put(row, new StatusRow(
                owned(row.getNamespace(), sprites.get("full").getAsString()),
                owned(row.getNamespace(), sprites.get("half").getAsString()),
                owned(row.getNamespace(), sprites.get("empty").getAsString()),
                sprites.has("marker") ? owned(row.getNamespace(), sprites.get("marker").getAsString()) : null,
                slots, Math.clamp(data.get("value").getAsInt(), 0, slots * 2),
                Math.clamp(data.has("reserve") ? data.get("reserve").getAsInt() : 0, 0, slots * 2), System.nanoTime()));
    }

    // 26.3 moved RenderPipeline to RenderPearl. Bind its native sprite method once for either ABI.
    private static final class SpriteMethod {
        static final java.lang.invoke.MethodHandle BLIT = resolve();

        static java.lang.invoke.MethodHandle resolve() {
            try {
                java.lang.reflect.Field field;
                try { field = Class.forName("net.minecraft.client.renderer.RenderPipelines").getField("GUI_TEXTURED"); }
                catch (ClassNotFoundException | NoSuchFieldException newer) {
                    field = Class.forName("net.minecraft.client.gui.GuiPipeline").getField("TEXTURED");
                }
                java.lang.reflect.Method method = GuiGraphicsExtractor.class.getMethod("blitSprite",
                        field.getType(), Identifier.class, int.class, int.class, int.class, int.class);
                return java.lang.invoke.MethodHandles.insertArguments(
                        java.lang.invoke.MethodHandles.publicLookup().unreflect(method), 1, field.get(null));
            } catch (ReflectiveOperationException missing) {
                return null;
            }
        }
    }

    private static void drawSprite(GuiGraphicsExtractor graphics, Identifier id, int x, int y, int w, int h) {
        try {
            SpriteMethod.BLIT.invokeExact(graphics, id, x, y, w, h);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    public void render(GuiGraphicsExtractor graphics) {
        display.render(graphics);
        Minecraft client = Minecraft.getInstance();
        rows.values().removeIf(row -> System.nanoTime() - row.updated > 3_000_000_000L);
        if (rows.isEmpty() || client.player == null || client.gameMode == null
                || !client.gameMode.canHurtPlayer() || client.player.isPassenger()) {
            return;
        }
        int y = graphics.guiHeight() - 49;
        if (client.player.isEyeInFluid(FluidTags.WATER) || client.player.getAirSupply() < client.player.getMaxAirSupply()) {
            y -= 10;
        }
        for (StatusRow row : rows.values()) {
            int right = graphics.guiWidth() / 2 + 91;
            boolean pack = SpriteMethod.BLIT != null && client.getResourceManager().getResource(row.full.withPath(
                    "textures/gui/sprites/" + row.full.getPath() + ".png")).isPresent();
            for (int index = 0; index < row.slots; index++) {
                int value = row.value - index * 2;
                int x = right - 9 - index * 8;
                if (pack) {
                    drawSprite(graphics,
                            value >= 2 ? row.full : value == 1 ? row.half : row.empty, x, y, 9, 9);
                    if (row.marker != null && row.reserve > index * 2) {
                        drawSprite(graphics, row.marker, x, y, 9, 9);
                    }
                } else {
                    graphics.fill(x + 2, y + 1, x + 7, y + 8, 0xFF27394B);
                    if (value > 0) {
                        graphics.fill(x + 3, y + (value == 1 ? 5 : 2), x + 6, y + 7, 0xFF55FFFF);
                    }
                }
            }
            y -= 12;
        }
    }

    private static Identifier owned(String namespace, String text) {
        Identifier id = Identifier.parse(text);
        if (!id.getNamespace().equals(namespace)) throw new IllegalArgumentException("Identifier is outside the catalog namespace");
        return id;
    }

    private static JsonObject json(byte[] bytes) {
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static List<ItemStack> stacks(String namespace, JsonArray values, int limit) {
        if (values.size() > limit) throw new IllegalArgumentException("Too many item variants");
        List<ItemStack> result = new ArrayList<>();
        for (com.google.gson.JsonElement value : values) result.add(stack(namespace, value.getAsJsonObject()));
        return List.copyOf(result);
    }

    private static ItemStack stack(String namespace, JsonObject value) {
        Identifier itemId = Identifier.parse(value.get("item").getAsString());
        net.minecraft.core.Holder<net.minecraft.world.item.Item> item = BuiltInRegistries.ITEM.get(itemId).orElseThrow();
        ItemStack stack = new ItemStack(item, value.has("count") ? Math.clamp(value.get("count").getAsInt(), 1, 99) : 1);
        if (value.has("potion")) {
            net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion> potion = BuiltInRegistries.POTION.get(Identifier.parse(value.get("potion").getAsString())).orElseThrow();
            stack.set(DataComponents.POTION_CONTENTS, new PotionContents(potion));
        }
        if (value.has("id")) {
            stack.set(DataComponents.ITEM_MODEL, owned(namespace, value.get("id").getAsString()));
            String name = value.get("name").getAsString();
            TextColor color = value.has("name_color") ? TextColor.parseColor(value.get("name_color").getAsString())
                    .result().orElse(null) : null;
            stack.set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle(style ->
                    color != null ? style.withColor(color).withItalic(false) : style.withItalic(false)));
            CompoundTag tags = new CompoundTag();
            if (value.has("pdc")) {
                value.getAsJsonObject("pdc").entrySet().forEach(field -> {
                    Identifier id = owned(namespace, field.getKey());
                    com.google.gson.JsonPrimitive primitive = field.getValue().getAsJsonPrimitive();
                    if (primitive.isNumber()) tags.putInt(id.toString(), primitive.getAsInt());
                    else if (primitive.isString()) tags.putString(id.toString(), primitive.getAsString());
                    else throw new IllegalArgumentException("Unsupported PDC type");
                });
            }
            if (!tags.isEmpty()) {
                CompoundTag bukkit = new CompoundTag();
                bukkit.put("PublicBukkitValues", tags);
                stack.set(DataComponents.CUSTOM_DATA, CustomData.of(bukkit));
            }
            if (value.has("max_stack")) stack.set(DataComponents.MAX_STACK_SIZE,
                    Math.clamp(value.get("max_stack").getAsInt(), 1, 99));
        }
        return stack;
    }
}
