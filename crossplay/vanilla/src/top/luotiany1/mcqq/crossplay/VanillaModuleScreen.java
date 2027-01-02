package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Local module inventory, independent of server-controlled display models. */
final class VanillaModuleScreen extends Screen {
    private final Screen parent;
    VanillaModuleScreen(Screen parent) { super(Component.literal("VanillaMaster 模块")); this.parent=parent; }
    public void extractRenderState(GuiGraphicsExtractor graphics,int mouseX,int mouseY,float delta) { extractRenderState(graphics); }
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        graphics.fill(0,0,width,height,0xe0182028);
        graphics.text(Minecraft.getInstance().font,"VanillaMaster 模块",24,20,0xffffffff);
        int y=52;
        for(var item:JsonParser.parseString(VanillaModules.json()).getAsJsonArray()) {
            var module=item.getAsJsonObject();
            graphics.text(Minecraft.getInstance().font,module.get("id").getAsString()+"  "+module.get("version").getAsString()+"  [已加载]",24,y,0xffa8e8c5);
            y+=22;
        }
        graphics.text(Minecraft.getInstance().font,"Escape 返回",24,height-25,0xffbec8d0);
    }
    @Override public void onClose() { Minecraft.getInstance().gui.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
