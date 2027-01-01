package top.luotiany1.mcqq.crossplay;

import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.RegisterEvent;

final class ForgeRender264 {
    static void install(GalNative state) {
        RegisterEvent.getBus(ModList.getModContainerById("forgemaster").get().getModBusGroup()).addListener(event ->
                event.register(ClientRegistries.ENTITY_RENDERER, helper ->
                        state.finish(type -> helper.register(BuiltInRegistries.ENTITY_TYPE.getKey(type), new GalNative.RendererFactory()))));
    }
}
