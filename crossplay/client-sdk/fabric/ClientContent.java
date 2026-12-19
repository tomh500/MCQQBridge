package top.luotiany1.mcqq.clientsdk;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import top.luotiany1.mcqq.crossplay.GalCatalogPages;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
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
import org.slf4j.LoggerFactory;
import top.luotiany1.mcqq.crossplay.FabricMaster;
import top.luotiany1.mcqq.crossplay.GalApi;

public final class ClientContent implements ClientModInitializer {
    private final GalCatalogPages pages = new GalCatalogPages();
    private final CatalogConsent consent = new CatalogConsent(pages);
    static final String HUD_ACTION = "mastergal:status_row_v1";
    private static final Map<String, Catalog> catalogs = new LinkedHashMap<>();
    private final Map<Identifier, StatusRow> rows = new LinkedHashMap<>();
    static Consumer<List<Catalog>> catalogsChanged = ignored -> {};

    static volatile Consumer<List<Catalog>> reiChanged = ignored -> {};
    static volatile boolean jeiActive, reiActive;
    record Recipe(Identifier id, String label, List<List<ItemStack>> inputs, ItemStack output, String type, int ticks) {}
    record Catalog(String namespace, List<ItemStack> items, List<Recipe> recipes, CreativeSections sections) {}
    private record StatusRow(Identifier full, Identifier half, Identifier empty, Identifier marker,
                             int slots, int value, int reserve, long updated) {}

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("mastergal", path);
    }

    static List<Catalog> catalogs() {
        return List.copyOf(catalogs.values());
    }

    @Override
    public void onInitializeClient() {
        try {
            register();
        } catch (LinkageError incompatible) {
            LoggerFactory.getLogger("FabricMaster").warn("Client content API unavailable", incompatible);
        }
    }

    private void register() {
        GalApi<Minecraft> api = FabricMaster.api();
        var display = new top.luotiany1.mcqq.crossplay.GalDisplay(api);
        api.onRequest("mastergal:sdk_profile_v1", (client, bytes) -> {
            if (bytes.length != 0) return null;
            String sdk = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("fabric-api")
                    .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
            return ("fabric|" + net.minecraft.SharedConstants.getCurrentVersion().id() + "|" + sdk
                    + "|CREATIVE_TAB" + (jeiActive ? ",JEI" : "") + (reiActive ? ",REI" : ""))
                    .getBytes(StandardCharsets.US_ASCII);
        });
        pages.register(api, ClientContent::receiveCatalog, consent::request);
        ClientTickEvents.END_CLIENT_TICK.register(consent::tick);
        api.onEvent(HUD_ACTION, (client, bytes) -> receiveRow(bytes));
        api.onReady(client -> reset());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> reset());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            if (client.getConnection() == null || client.getConnection() == handler) {
                display.reset(client);
                reset();
            }
        }));
        HudElementRegistry.attachElementBefore(VanillaHudElements.FOOD_BAR, id("server_status_rows"),
                (graphics, delta) -> { display.render(graphics); render(graphics); });
    }

    private void reset() {
        rows.clear();
        pages.clear();
        consent.reset(Minecraft.getInstance());
        catalogs.clear();
        changed();
    }

    private static void changed() {
        try { ContentCreativeTab.refresh(); }
        catch (RuntimeException | LinkageError e) { LoggerFactory.getLogger("MasterGAL").warn("Creative tab refresh failed", e); }
        try { catalogsChanged.accept(catalogs()); }
        catch (RuntimeException e) { LoggerFactory.getLogger("MasterGAL").warn("JEI refresh failed", e); }
        try { reiChanged.accept(catalogs()); }
        catch (RuntimeException e) { LoggerFactory.getLogger("MasterGAL").warn("REI refresh failed", e); }
    }

    private static void receiveCatalog(JsonObject payload) {
        try {
            Catalog next = decodeCatalog(payload);
            if (next.items().isEmpty() && next.recipes().isEmpty()) {
                catalogs.remove(next.namespace());
            } else if (catalogs.containsKey(next.namespace()) || catalogs.size() < 16) {
                catalogs.put(next.namespace(), next);
            }
            changed();
        } catch (RuntimeException invalid) {
            LoggerFactory.getLogger("MasterGAL Client SDK").warn("Rejected a server content catalog", invalid);
        }
    }

    static byte[] inflate(byte[] compressed) {
        return GalCatalogPages.inflate(compressed);
    }

    private void receiveRow(byte[] payload) {
        JsonObject data = json(payload);
        Identifier row = Identifier.parse(data.get("id").getAsString());
        if (row.getNamespace().equals("minecraft") || row.getNamespace().equals("mastergal")) return;
        if (!data.get("visible").getAsBoolean()) {
            rows.remove(row);
            return;
        }
        if (!rows.containsKey(row) && rows.size() >= 3) {
            return;
        }
        int slots = Math.clamp(data.get("slots").getAsInt(), 1, 10);
        var sprites = data.getAsJsonObject("sprites");
        rows.put(row, new StatusRow(
                owned(row.getNamespace(), sprites.get("full").getAsString()),
                owned(row.getNamespace(), sprites.get("half").getAsString()),
                owned(row.getNamespace(), sprites.get("empty").getAsString()),
                sprites.has("marker") ? owned(row.getNamespace(), sprites.get("marker").getAsString()) : null,
                slots, Math.clamp(data.get("value").getAsInt(), 0, slots * 2),
                Math.clamp(data.has("reserve") ? data.get("reserve").getAsInt() : 0, 0, slots * 2), System.nanoTime()));
    }

    private void render(GuiGraphicsExtractor graphics) {
        var client = Minecraft.getInstance();
        rows.values().removeIf(row -> System.nanoTime() - row.updated() > 3_000_000_000L);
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
            boolean pack = client.getResourceManager().getResource(row.full().withPath(
                    "textures/gui/sprites/" + row.full().getPath() + ".png")).isPresent();
            for (int index = 0; index < row.slots(); index++) {
                int value = row.value() - index * 2;
                int x = right - 9 - index * 8;
                if (pack) {
                    graphics.blitSprite(RenderPipelines.GUI_TEXTURED,
                            value >= 2 ? row.full() : value == 1 ? row.half() : row.empty(), x, y, 9, 9);
                    if (row.marker() != null && row.reserve() > index * 2) {
                        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, row.marker(), x, y, 9, 9);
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

    static Catalog decodeCatalog(byte[] bytes) {
        return decodeCatalog(json(bytes));
    }

    private static Catalog decodeCatalog(JsonObject data) {
        String namespace = data.get("namespace").getAsString();
        if (data.get("version").getAsInt() != 1 || !namespace.matches("[a-z0-9_.-]{1,32}")
                || namespace.equals("minecraft") || namespace.equals("mastergal")) {
            throw new IllegalArgumentException("Invalid catalog namespace");
        }
        List<ItemStack> items = stacks(namespace, data.getAsJsonArray("items"), GalCatalogPages.MAX_ITEMS);
        if (items.stream().anyMatch(item -> !custom(item, namespace))) {
            throw new IllegalArgumentException("Catalog item has no model ID from the catalog namespace");
        }
        JsonArray entries = data.getAsJsonArray("recipes");
        if (entries.size() > GalCatalogPages.MAX_RECIPES) {
            throw new IllegalArgumentException("Too many recipes");
        }
        List<Recipe> recipes = new ArrayList<>();
        for (var value : entries) {
            var entry = value.getAsJsonObject();
            var slots = entry.getAsJsonArray("inputs");
            if (slots.size() > 9) throw new IllegalArgumentException("Recipe layout exceeds nine slots");
            List<List<ItemStack>> inputs = new ArrayList<>();
            for (var slot : slots) inputs.add(stacks(namespace, slot.getAsJsonArray(), 128));
            recipes.add(new Recipe(owned(namespace, entry.get("id").getAsString()),
                    entry.get("label").getAsString(), List.copyOf(inputs), stack(namespace, entry.getAsJsonObject("output")),
                    entry.has("type") ? entry.get("type").getAsString() : "crafting_shapeless",
                    entry.has("ticks") ? Math.clamp(entry.get("ticks").getAsInt(), 0, 72000) : 0));
        }
        return new Catalog(namespace, items, List.copyOf(recipes), CreativeSections.parse(data, items.size()));
    }

    static boolean custom(ItemStack stack, String namespace) {
        Identifier model = stack.get(DataComponents.ITEM_MODEL);
        return model != null && model.getNamespace().equals(namespace);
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
        for (var value : values) result.add(stack(namespace, value.getAsJsonObject()));
        return List.copyOf(result);
    }

    private static ItemStack stack(String namespace, JsonObject value) {
        Identifier itemId = Identifier.parse(value.get("item").getAsString());
        var item = BuiltInRegistries.ITEM.get(itemId).orElseThrow();
        var stack = new ItemStack(item, value.has("count") ? Math.clamp(value.get("count").getAsInt(), 1, 99) : 1);
        if (value.has("potion")) {
            var potion = BuiltInRegistries.POTION.get(Identifier.parse(value.get("potion").getAsString())).orElseThrow();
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
                    var primitive = field.getValue().getAsJsonPrimitive();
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
