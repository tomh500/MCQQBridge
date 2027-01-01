package top.luotiany1.mcqq.clientsdk;

import com.google.gson.JsonObject;
import java.util.List;

record CreativeSections(int count, String blocksTitle, String itemsTitle, java.util.Set<Integer> hidden) {
    static CreativeSections parse(JsonObject data, int size) {
        int count = 0;
        if (data.has("block_count")) {
            var field = data.getAsJsonPrimitive("block_count");
            if (!field.isNumber()) throw new IllegalArgumentException("Expected integer block_count");
            count = Integer.parseInt(field.getAsString());
            if (count < 0 || count > size) throw new IllegalArgumentException("Invalid block_count");
        }
        var hidden = new java.util.HashSet<Integer>();
        if (data.has("items")) {
            int index = 0;
            for (var element : data.getAsJsonArray("items")) {
                var item = element.getAsJsonObject();
                if (item.has("creative") && !item.get("creative").getAsBoolean()) hidden.add(index);
                index++;
            }
        }
        return new CreativeSections(count, title(data, "blocks_title"), title(data, "items_title"),
                java.util.Set.copyOf(hidden));
    }

    private static String title(JsonObject data, String field) {
        if (!data.has(field)) return "";
        var value = data.getAsJsonPrimitive(field);
        if (!value.isString()) throw new IllegalArgumentException("Expected text " + field);
        String text = value.getAsString().strip();
        return text.length() > 64 || text.chars().anyMatch(Character::isISOControl) ? "" : text;
    }

    static String title(boolean blocks, List<CreativeSections> sections) {
        if (sections.size() == 1) {
            var single = sections.getFirst();
            String label = blocks ? single.blocksTitle : single.itemsTitle;
            if (!label.isEmpty()) return label;
        }
        return blocks ? "服务器方块" : "服务器物品";
    }

    <T> List<T> select(List<T> all, boolean blocks) {
        return java.util.stream.IntStream.range(blocks ? 0 : count, blocks ? count : all.size())
                .filter(i -> !hidden.contains(i)).mapToObj(all::get).toList();
    }
}
