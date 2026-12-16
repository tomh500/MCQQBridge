package top.luotiany1.mcqq.crossplay;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaHudLayers;

/** Native HUD registration for this NeoForge API. */
public final class NeoForgeHud264 {
    public static void install(IEventBus bus, Consumer<GuiGraphicsExtractor> render) {
        bus.addListener((RegisterHudLayersEvent event) -> event.registerAbove(VanillaHudLayers.FOOD_LEVEL,
                Identifier.parse("mastergal:server_status_rows"), render::accept));
    }
}
