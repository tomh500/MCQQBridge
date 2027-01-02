package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiScreen;

final class LegacyModuleScreen extends GuiScreen {
    private final GuiScreen parent;
    LegacyModuleScreen(GuiScreen parent) { this.parent=parent; }
    @Override public void initGui() {
        if(LegacyRawInput.installed()) buttonList.add(new net.minecraft.client.gui.GuiButton(1,24,height-60,220,20,rawLabel()));
    }
    private static String rawLabel() { return "原始输入："+(LegacyRawInput.enabled() ? "开启" : "关闭"); }
    @Override protected void actionPerformed(net.minecraft.client.gui.GuiButton button) {
        if(button.id==1) { LegacyRawInput.toggle(); button.displayString=rawLabel(); }
    }
    @Override public void drawScreen(int x,int y,float delta) {
        drawRect(0,0,width,height,0xe0182028);
        fontRenderer.drawStringWithShadow("VanillaMaster 模块",24,20,0xffffffff);
        int top=52;
        for(com.google.gson.JsonElement item:new JsonParser().parse(VanillaModules.json()).getAsJsonArray()) {
            com.google.gson.JsonObject module=item.getAsJsonObject();
            fontRenderer.drawStringWithShadow(module.get("id").getAsString()+"  "+module.get("version").getAsString()+"  [已加载]",24,top,0xffa8e8c5);
            top+=22;
        }
        fontRenderer.drawStringWithShadow("Escape 返回",24,height-25,0xffbec8d0);
        super.drawScreen(x,y,delta);
    }
    @Override protected void keyTyped(char character,int key) throws java.io.IOException {
        if(key==1) mc.displayGuiScreen(parent); else super.keyTyped(character,key);
    }
    @Override public boolean doesGuiPauseGame() { return false; }
}
