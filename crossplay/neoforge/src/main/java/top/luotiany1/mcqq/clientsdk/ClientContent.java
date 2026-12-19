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
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.CustomData;
import org.slf4j.LoggerFactory;

public final class ClientContent {
    static final String CATALOG_ACTION = "mastergal:content_catalog_v1";
    static final String HUD_ACTION = "mastergal:status_row_v1";
    private static final Map<String, Catalog> catalogs = new LinkedHashMap<>();

    static Consumer<List<Catalog>> catalogsChanged = ignored -> {};

    static volatile Consumer<List<Catalog>> reiChanged = ignored -> {};
    static volatile boolean jeiActive, reiActive;
    record Recipe(Identifier id, String label, List<List<ItemStack>> inputs, ItemStack output, String type, int ticks) {}
    record Catalog(String namespace, List<ItemStack> items, List<Recipe> recipes) {}
    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("mastergal", path);
    }

    static List<Catalog> catalogs() {
        return List.copyOf(catalogs.values());
    }

    public static String viewers() {
        return "BROWSER" + (jeiActive ? ",JEI" : "") + (reiActive ? ",REI" : "");
    }

    public static void update(byte[] bytes) {
        if (bytes == null) {
            catalogs.clear();
            changed();
        } else {
            receiveCatalog(bytes);
        }
    }

    private static void changed() {
        try { catalogsChanged.accept(catalogs()); }
        catch (RuntimeException e) { LoggerFactory.getLogger("MasterGAL").warn("JEI refresh failed", e); }
        try { reiChanged.accept(catalogs()); }
        catch (RuntimeException e) { LoggerFactory.getLogger("MasterGAL").warn("REI refresh failed", e); }
    }

    private static void receiveCatalog(byte[] payload) {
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

    static Catalog decodeCatalog(byte[] bytes) {
        var data = json(bytes);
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
        return new Catalog(namespace, items, List.copyOf(recipes));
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
