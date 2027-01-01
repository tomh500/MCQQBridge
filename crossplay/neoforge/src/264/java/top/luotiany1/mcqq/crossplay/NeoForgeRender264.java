package top.luotiany1.mcqq.crossplay;

import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.RegisterEvent;

final class NeoForgeRender264 {
    static void install(IEventBus bus, GalNative state) {
        bus.addListener((RegisterEvent event) ->
                event.register(ClientRegistries.ENTITY_RENDERER, helper ->
                        state.finish(type -> helper.register(BuiltInRegistries.ENTITY_TYPE.getKey(type), new GalNative.RendererFactory()))));
    }
}
