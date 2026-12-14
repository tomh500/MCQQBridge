import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.*;
import net.minecraft.world.item.component.CustomData;

class WaterProbe {
    static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(net.minecraft.data.registries.VanillaRegistries.createLookup())
                .forEach(net.minecraft.core.component.DataComponentInitializers.PendingComponents::apply);
        var brewing = PotionBrewing.bootstrap(FeatureFlags.DEFAULT_FLAGS);
        String[] ids = {"dirty", "slightly_dirty", "acceptable", "purified"};
        String[] names = {"污水", "微浊水", "可饮用水", "净化水"};
        for (int purity = 0; purity < 4; purity++) {
            ItemStack water = PotionContents.createItemStack(Items.POTION, Potions.WATER);
            var tags = new CompoundTag();
            tags.putInt("galthirst:purity", purity);
            var custom = new CompoundTag();
            custom.put("PublicBukkitValues", tags);
            water.set(DataComponents.CUSTOM_DATA, CustomData.of(custom));
            water.set(DataComponents.ITEM_MODEL, net.minecraft.resources.Identifier.parse("galthirst:water_bottle_" + ids[purity]));
            water.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal(names[purity]));
            check(water.is(Items.POTION), "vanilla item");
            check(water.get(DataComponents.POTION_CONTENTS).is(Potions.WATER), "vanilla water contents");
            check(water.get(DataComponents.CONSUMABLE) != null, "drinkable");
            check(water.get(DataComponents.USE_REMAINDER).convertInto().create().is(Items.GLASS_BOTTLE), "empty bottle");
            ItemStack wort = new ItemStack(Items.NETHER_WART);
            check(brewing.hasMix(water, wort), "nether wart accepts tagged water");
            ItemStack awkward = brewing.mix(wort, water);
            check(awkward.is(Items.POTION) && awkward.get(DataComponents.POTION_CONTENTS).is(Potions.AWKWARD)
                    && !awkward.has(DataComponents.CUSTOM_DATA), "vanilla awkward potion");
            ItemStack splash = brewing.mix(new ItemStack(Items.GUNPOWDER), water);
            check(splash.is(Items.SPLASH_POTION) && splash.get(DataComponents.POTION_CONTENTS).is(Potions.WATER),
                    "splash water");
        }
        System.out.println("PASS all four tagged waters: native water identity, consumable, glass remainder, awkward and splash brewing");
    }
}

