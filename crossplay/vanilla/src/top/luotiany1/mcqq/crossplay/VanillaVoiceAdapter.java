package top.luotiany1.mcqq.crossplay;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public interface VanillaVoiceAdapter {
    void initialize(GalApi<Minecraft> api);
    void tick(Minecraft client);
    void draw(GuiGraphicsExtractor graphics);
    void reset();
    void requestSettings();
    void close();
}
