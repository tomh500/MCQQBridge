package top.luotiany1.mcqq.crossplay;

import net.minecraftforge.client.event.EntityRenderersEvent;

final class ForgeRender262 {
    static void install(GalNative state) {
        EntityRenderersEvent.RegisterRenderers.BUS.addListener(event ->
                state.finish(type -> event.registerEntityRenderer(type, GalNative.Renderer::new)));
    }
}
