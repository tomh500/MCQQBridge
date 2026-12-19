package top.luotiany1.mcqq.crossplay;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

final class NeoForgeRender262 {
    static void install(IEventBus bus, GalNative state) {
        bus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                state.finish(type -> event.registerEntityRenderer(type, GalNative.Renderer::new)));
    }
}
