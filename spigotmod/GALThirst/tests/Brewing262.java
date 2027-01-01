import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.alchemy.PotionBrewing;

class Brewing262 {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(net.minecraft.data.registries.VanillaRegistries.createLookup())
                .forEach(net.minecraft.core.component.DataComponentInitializers.PendingComponents::apply);
        var brewing = PotionBrewing.bootstrap(FeatureFlags.DEFAULT_FLAGS);
        WaterProbe.verify((water, reagent) -> {
            WaterProbe.check(brewing.hasMix(water, reagent), "no matching vanilla mix");
            return brewing.mix(reagent, water);
        });
    }
}
