package top.luotiany1.mcqq.clientsdk;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Uses the vanilla registries without launching a game or loading a viewer. */
public final class ViewerCatalogTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BuiltInRegistries.ITEM.listElements().forEach(item -> item.bindComponents(DataComponentMap.EMPTY));
        var data = JsonParser.parseString("""
                {"version":1,"namespace":"sample","items":[],"recipes":[
                  {"id":"sample:shaped","label":"Table","type":"crafting_shaped",
                   "inputs":[[],[{"item":"paper","id":"sample:i435","name":"Part"}],[],[],[],[],[],[],[]],
                   "output":{"item":"paper","id":"sample:i0","name":"Result","count":4}},
                  {"id":"sample:press","label":"Press","type":"compressor",
                   "inputs":[[{"item":"paper"},{"item":"stone"}]],
                   "output":{"item":"paper","id":"sample:i435","name":"Part"}}]}
                """).getAsJsonObject();
        JsonArray items = data.getAsJsonArray("items");
        for (int i = 0; i < 436; i++) {
            var item = new JsonObject();
            item.addProperty("item", "paper");
            item.addProperty("id", "sample:i" + i);
            item.addProperty("name", "Part " + i);
            if (i >= 284) item.addProperty("creative", false);
            var tags = new JsonObject();
            tags.addProperty("sample:index", i);
            item.add("pdc", tags);
            items.add(item);
        }
        items.add(items.get(0).deepCopy());
        var catalog = ClientContent.decodeCatalog(data.toString().getBytes(StandardCharsets.UTF_8));
        if (catalog.items().size() != 436) throw new AssertionError("hidden entries or aliases");
        var shaped = catalog.recipes().getFirst();
        var press = catalog.recipes().getLast();
        var part = catalog.items().getLast();
        var other = catalog.items().get(1);
        var paper = new ItemStack(Items.PAPER);
        var legacy = new ItemStack(Items.STONE);
        legacy.set(DataComponents.ITEM_MODEL, part.get(DataComponents.ITEM_MODEL));
        if (shaped.inputs().size() != 9 || !shaped.inputs().getFirst().isEmpty()
                || !ItemStack.isSameItemSameComponents(shaped.inputs().get(1).getFirst(), part)
                || shaped.output().getCount() != 4 || !shaped.matches(part, true)
                || shaped.matches(other, true) || shaped.matches(paper, true)
                || !press.matches(legacy, false) || press.matches(other, false)
                || !press.matches(paper, true) || press.matches(part, true)
                || !press.matches(new ItemStack(Items.STONE), true)) throw new AssertionError("recipe identity");
        System.out.println("PASS 436 models, 152 hidden, aliases, shaped slots, counts and reverse queries");
    }
}
