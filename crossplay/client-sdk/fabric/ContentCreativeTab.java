package top.luotiany1.mcqq.clientsdk;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class ContentCreativeTab implements ModInitializer {
    private static CreativeModeTab tab;

    @Override
    public void onInitialize() {
        try {
            register();
        } catch (LinkageError incompatible) {
            tab = null;
            org.slf4j.LoggerFactory.getLogger("FabricMaster").warn("Creative tab API unavailable", incompatible);
        }
    }

    private static void register() {
        ResourceKey<CreativeModeTab> key = ResourceKey.create(Registries.CREATIVE_MODE_TAB, ClientContent.id("server_content"));
        tab = Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, key,
                FabricCreativeModeTab.builder().title(Component.literal("服务器物品"))
                        .icon(() -> new ItemStack(Items.CHEST)).build());
        CreativeModeTabEvents.modifyOutputEvent(key).register(output -> ClientContent.catalogs().reversed()
                .forEach(catalog -> catalog.items().reversed().forEach(stack -> output.prepend(stack.copy()))));
    }

    static void refresh() {
        var level = Minecraft.getInstance().level;
        if (tab != null && level != null) {
            tab.buildContents(new CreativeModeTab.ItemDisplayParameters(level.enabledFeatures(), false, level.registryAccess()));
        }
    }
}
