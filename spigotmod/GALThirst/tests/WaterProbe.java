import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.*;
import net.minecraft.world.item.component.CustomData;

class WaterProbe {
    static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
    static void verify(java.util.function.BiFunction<ItemStack, ItemStack, ItemStack> mix) {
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
            ItemStack awkward = mix.apply(water, wort);
            check(awkward.is(Items.POTION) && awkward.get(DataComponents.POTION_CONTENTS).is(Potions.AWKWARD)
                    && !awkward.has(DataComponents.CUSTOM_DATA), "vanilla awkward potion");
            ItemStack splash = mix.apply(water, new ItemStack(Items.GUNPOWDER));
            check(splash.is(Items.SPLASH_POTION) && splash.get(DataComponents.POTION_CONTENTS).is(Potions.WATER),
                    "splash water");
        }
        System.out.println("PASS all four tagged waters: native water identity, consumable, glass remainder, awkward and splash brewing");
    }
}

