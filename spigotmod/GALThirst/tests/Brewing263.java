import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.BrewingInput;
import net.minecraft.world.item.crafting.BrewingRecipe;

class Brewing263 {
    static BrewingRecipe load(HolderLookup.Provider provider, String reagent) throws IOException {
        String path = "/data/minecraft/recipe/brewing/potion_water_" + reagent + ".json";
        try (var stream = Brewing263.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing recipe " + path);
            var data = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            return BrewingRecipe.MAP_CODEC.codec()
                    .parse(provider.createSerializationContext(JsonOps.INSTANCE), data).getOrThrow();
        }
    }

    public static void main(String[] args) throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup = VanillaRegistries.createReloadableLookup(VanillaRegistries.createWorldLookup());
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup)
                .forEach(net.minecraft.core.component.DataComponentInitializers.PendingComponents::apply);
        var awkward = load(lookup, "nether_wart");
        var splash = load(lookup, "gunpowder");
        WaterProbe.verify((water, reagent) -> {
            var input = new BrewingInput(water, reagent);
            var recipe = reagent.is(Items.NETHER_WART) ? awkward : splash;
            WaterProbe.check(recipe.matches(input), "tagged water rejected by vanilla recipe");
            return recipe.assemble(input);
        });
    }
}
