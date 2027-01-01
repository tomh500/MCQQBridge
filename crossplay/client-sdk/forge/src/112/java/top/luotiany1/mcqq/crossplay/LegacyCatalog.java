package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class LegacyCatalog {
    final String namespace;
    final List<Entry> items = new ArrayList<>();
    final List<Recipe> recipes = new ArrayList<>();

    LegacyCatalog(JsonObject data) {
        namespace = data.get("namespace").getAsString();
        Set<String> seen = new HashSet<>();
        for (JsonElement value : data.getAsJsonArray("items")) {
            Entry entry = new Entry(namespace, value.getAsJsonObject());
            if (!entry.custom || !seen.add(entry.id)) throw new IllegalArgumentException("Invalid catalog ID");
            items.add(entry);
        }
        seen.clear();
        for (JsonElement value : data.getAsJsonArray("recipes")) {
            JsonObject recipe = value.getAsJsonObject();
            if (!seen.add(owned(namespace, recipe))) throw new IllegalArgumentException("Duplicate recipe");
            recipes.add(new Recipe(namespace, recipe));
        }
    }

    private static String owned(String namespace, JsonObject value) {
        String id = value.get("id").getAsString();
        if (!id.startsWith(namespace + ":") || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]{1,128}") || id.contains(".."))
            throw new IllegalArgumentException("Invalid identifier");
        return id;
    }

    static final class Entry {
        final String carrier, id, name;
        final boolean custom;
        final int count;

        Entry(String namespace, JsonObject value) {
            carrier = value.get("item").getAsString();
            if (!carrier.matches("[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,128}") || carrier.contains(".."))
                throw new IllegalArgumentException("Invalid carrier");
            custom = value.has("id");
            id = custom ? owned(namespace, value) : carrier;
            name = custom ? value.get("name").getAsString() : carrier;
            if (name.length() > 256) throw new IllegalArgumentException("Oversize name");
            count = value.has("count") ? Math.min(99, Math.max(1, value.get("count").getAsInt())) : 1;
        }
    }

    static final class Recipe {
        final List<List<Entry>> inputs = new ArrayList<>();
        final Entry output;
        final String label;

        Recipe(String namespace, JsonObject recipe) {
            label = recipe.get("label").getAsString();
            output = new Entry(namespace, recipe.getAsJsonObject("output"));
            JsonArray slots = recipe.getAsJsonArray("inputs");
            if (slots.size() > 9 || label.length() > 256) throw new IllegalArgumentException("Invalid recipe");
            for (JsonElement slot : slots) {
                List<Entry> choices = new ArrayList<>();
                if (slot.getAsJsonArray().size() > 128) throw new IllegalArgumentException("Too many alternatives");
                for (JsonElement item : slot.getAsJsonArray()) choices.add(new Entry(namespace, item.getAsJsonObject()));
                inputs.add(choices);
            }
        }

        boolean matches(String id, boolean input) {
            if (!input) return output.id.equals(id);
            for (List<Entry> choices : inputs) for (Entry choice : choices)
                if (choice.id.equals(id)) return true;
            return false;
        }
    }
}
