package top.luotiany1.mcqq.crossplay;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/** Native HUD registration for this NeoForge API. */
public final class NeoForgeHud262 {
    public static void install(IEventBus bus, Consumer<GuiGraphicsExtractor> render) {
        bus.addListener((RegisterGuiLayersEvent event) -> event.registerAbove(VanillaGuiLayers.FOOD_LEVEL,
                Identifier.parse("mastergal:server_status_rows"), (graphics, delta) -> render.accept(graphics)));
    }
}
