package top.luotiany1.mcqq.crossplay;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.registries.RegisterEvent;

final class NeoForgeNative {
    static void install(IEventBus modBus, GalEndpoint<Minecraft> endpoint) {
        GalNative state = GalNative.load(FMLPaths.CONFIGDIR.get(), endpoint);
        if (state == null) return;
        modBus.addListener((RegisterEvent event) -> {
            event.register(Registries.BLOCK, helper -> state.registerBlocks(helper::register));
            event.register(Registries.ITEM, helper -> state.registerItems(helper::register));
            event.register(Registries.ENTITY_TYPE, helper -> state.registerEntities(helper::register));
        });
        if (!state.needsRenderer()) return;
        String adapter = GalGeneration.latest(net.minecraft.SharedConstants.getCurrentVersion().id())
                ? "NeoForgeRender264" : "NeoForgeRender262";
        try {
            Class.forName("top.luotiany1.mcqq.crossplay." + adapter)
                    .getDeclaredMethod("install", IEventBus.class, GalNative.class).invoke(null, modBus, state);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            state.disable(error);
        }
    }
}
