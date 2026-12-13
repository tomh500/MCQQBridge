package top.luotiany1.mcqq.crossplay;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.Identifier;
import net.minecraftforge.client.event.AddGuiOverlayLayersEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.gui.overlay.ForgeLayeredDraw;

final class ForgeContent {
    static void install(ForgeClient client) {
        ServerContent content = new ServerContent(client.api());
        client.onSessionClosed(content::reset);
        client.api().onRequest("mastergal:sdk_profile_v1", (game, bytes) -> bytes.length == 0
                ? ("forge|" + net.minecraft.SharedConstants.getCurrentVersion().id() + "|"
                    + net.minecraftforge.versions.forge.ForgeVersion.getVersion() + "|BROWSER")
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII) : null);
        AddGuiOverlayLayersEvent.BUS.addListener(event -> event.getLayeredDraw().addAbove(
                ForgeLayeredDraw.HOTBAR_AND_DECOS, Identifier.parse("mastergal:server_status_rows"),
                ForgeLayeredDraw.HEALTH_BAR, (graphics, delta) -> content.render(graphics)));
        RegisterClientCommandsEvent.BUS.addListener(event -> event.getDispatcher().register(
                LiteralArgumentBuilder.<CommandSourceStack>literal("galcontent").executes(ctx -> content.open())));
    }
}
