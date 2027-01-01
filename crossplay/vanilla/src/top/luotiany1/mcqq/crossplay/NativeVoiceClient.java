package top.luotiany1.mcqq.crossplay;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Engine callbacks only; audio, session gating and UI decisions live in C++. */
public class NativeVoiceClient implements VanillaVoiceAdapter {
    @Override public void initialize(GalApi<Minecraft> api) {
        NativeVoiceBindings.initialize(api);
        NativeVoiceCore.initialize(Minecraft.getInstance().gameDirectory.toPath().resolve("config/galvoice.properties").toString());
        api.onEvent("galvoice:audio_v1", (client, bytes) -> NativeVoiceCore.receive(bytes,
                client.player == null ? "" : client.player.getUUID().toString(),
                client.player != null && api.canSendEvent(client, "galvoice:upload_v1")));
        api.onReady(client -> NativeVoiceCore.reset());
    }
    @Override public void tick(Minecraft client) { NativeVoiceBindings.tick(); }
    @Override public void draw(GuiGraphicsExtractor graphics) { NativeVoiceCore.draw(graphics, graphics.guiWidth(), graphics.guiHeight()); }
    @Override public void reset() { NativeVoiceCore.reset(); }
    @Override public void requestSettings() { NativeVoiceCore.requestSettings(); }
    @Override public void close() { NativeVoiceCore.close(); }
}
