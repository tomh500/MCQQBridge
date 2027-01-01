package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.zip.GZIPOutputStream;

public final class GalCatalogPagesTest {
    private final GalCatalogPages pages = new GalCatalogPages();
    private final ArrayList<JsonObject> ready = new ArrayList<>();

    private static byte[] compress(String text) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var out = new GZIPOutputStream(buffer)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return buffer.toByteArray();
    }

    private static JsonObject frame(String namespace, int page, int total, int items) {
        var data = new JsonObject();
        data.addProperty("namespace", namespace);
        data.addProperty("version", 1);
        data.addProperty("page", page);
        data.addProperty("pages", total);
        var values = new JsonArray();
        var recipes = new JsonArray();
        for (int i = 0; i < items; i++) {
            var value = new JsonObject();
            value.addProperty("id", namespace + ":item_" + (page * 128 + i));
            value.addProperty("item", "minecraft:paper");
            value.addProperty("name", "Catalog item " + i);
            values.add(value);
            if (i < 64) {
                var recipe = new JsonObject();
                recipe.addProperty("id", namespace + ":recipe_" + (page * 128 + i));
                recipe.addProperty("label", "Test recipe");
                recipe.add("inputs", new JsonArray());
                recipe.add("output", value);
                recipes.add(recipe);
            }
        }
        data.add("items", values);
        data.add("recipes", recipes);
        return data;
    }

    private void send(JsonObject data) throws IOException {
        pages.receive(compress(data.toString()), true, true, ready::add);
    }

    private static void reject(byte[] bytes, GalCatalogPages pages) {
        try {
            pages.receive(bytes, true, true, ignored -> { throw new AssertionError("Unexpected publication"); });
            throw new AssertionError("Expected rejection");
        } catch (IllegalArgumentException expected) {
            // A rejected batch must not affect the visible catalog.
        }
    }

    private void run() throws IOException {
        send(frame("demo", 0, 4, 128));
        send(frame("other", 0, 2, 1));
        send(frame("demo", 1, 4, 128));
        send(frame("demo", 2, 4, 128));
        if (!ready.isEmpty()) throw new AssertionError("Partial publish");
        send(frame("demo", 3, 4, 53));
        send(frame("other", 1, 2, 1));
        var full = ready.get(0);
        if (ready.size() != 2 || full.has("page") || full.has("pages")
                || full.getAsJsonArray("items").size() != 437 || full.getAsJsonArray("recipes").size() != 245
                || !full.getAsJsonArray("items").get(436).getAsJsonObject().get("id").getAsString().equals("demo:item_436")
                || ready.get(1).getAsJsonArray("items").size() != 2) throw new AssertionError("Merged data");

        send(frame("demo", 0, 2, 1));
        pages.clear();
        reject(compress(frame("demo", 1, 2, 1).toString()), pages);
        send(frame("demo", 0, 3, 1));
        reject(compress(frame("demo", 2, 3, 1).toString()), pages);
        reject(compress(frame("demo", 1, 3, 1).toString()), pages);
        send(frame("demo", 0, 3, 1));
        reject(compress(frame("demo", 1, 2, 1).toString()), pages);
        reject(compress(frame("demo", 0, 17, 1).toString()), pages);
        reject(compress(frame("demo", 0, 1, 129).toString()), pages);
        reject(new byte[8193], pages);
        reject(compress(" ".repeat(65537)), pages);
        reject(new byte[]{1,2}, pages);
        send(frame("demo", 0, 2, 1));
        var old = frame("demo", 0, 1, 0);
        old.remove("page");
        old.remove("pages");
        pages.receive(old.toString().getBytes(StandardCharsets.UTF_8), false, false, ready::add);
        reject(compress(frame("demo", 1, 2, 1).toString()), pages);
        send(frame("demo", 0, 1, 1));
        if (ready.size() != 4) throw new AssertionError("Unexpected publication count");
    }

    public static void main(String[] args) throws IOException {
        new GalCatalogPagesTest().run();
        System.out.println("PASS catalog assembly, 437 items + 245 recipes, reset and invalid frames");
    }
}
