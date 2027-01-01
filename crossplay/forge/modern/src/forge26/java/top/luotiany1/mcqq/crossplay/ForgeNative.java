package top.luotiany1.mcqq.crossplay;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.RegisterEvent;

final class ForgeNative {
    static void install(GalEndpoint<Minecraft> endpoint) {
        GalNative state = GalNative.load(FMLPaths.CONFIGDIR.get(), endpoint);
        if (state == null) return;
        RegisterEvent.getBus(ModList.getModContainerById("forgemaster").get().getModBusGroup()).addListener(event -> {
            event.register(Registries.BLOCK, helper -> state.registerBlocks(helper::register));
            event.register(Registries.ITEM, helper -> state.registerItems(helper::register));
            event.register(Registries.ENTITY_TYPE, helper -> state.registerEntities(helper::register));
        });
        if (!state.needsRenderer()) return;
        String adapter = GalGeneration.latest(net.minecraft.SharedConstants.getCurrentVersion().id())
                ? "ForgeRender264" : "ForgeRender262";
        try {
            Class.forName("top.luotiany1.mcqq.crossplay." + adapter)
                    .getDeclaredMethod("install", GalNative.class).invoke(null, state);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            state.disable(error);
        }
    }
}
