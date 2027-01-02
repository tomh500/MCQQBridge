package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

final class LegacyVoiceScreen extends GuiScreen implements NativeScreenAccess {
    private final GuiScreen parent;
    LegacyVoiceScreen(GuiScreen parent) { this.parent=parent; }
    @Override public void initGui() { NativeVoiceBindings.bindScreen(this); NativeVoiceCore.buildUi(this,width,height); }
    public void installButton(String text,int x,int y,int width,int action,boolean enabled,boolean trim) {
        GuiButton button=new GuiButton(action,x,y,width,20,text);
        button.enabled=enabled;
        buttonList.add(button);
    }
    public void installSlider(int action,int x,int y,int width,double gain) { buttonList.add(new Slider(action,x,y,width,gain)); }
    public void rebuild() { buttonList.clear(); initGui(); }
    public void closeFromNative() { mc.displayGuiScreen(parent); }
    @Override protected void actionPerformed(GuiButton button) throws IOException { if(!(button instanceof Slider)) NativeVoiceCore.action(button.id); }
    @Override public void drawScreen(int mouseX,int mouseY,float delta) {
        drawDefaultBackground();
        super.drawScreen(mouseX,mouseY,delta);
        NativeVoiceCore.drawUi(this,width);
    }
    @Override public boolean doesGuiPauseGame() { return false; }
    @Override public void onGuiClosed() { NativeVoiceCore.saveSettings(); NativeVoiceBindings.unbindScreen(this); }
    private static final class Slider extends GuiButton {
        private double gain;
        private boolean dragging;
        Slider(int action,int x,int y,int width,double gain) { super(action,x,y,width,20,""); this.gain=gain; caption(); }
        private void caption() { displayString=NativeVoiceCore.sliderLabel(id,gain); }
        private void update(int mouseX) { gain=Math.max(0,Math.min(2,(mouseX-x-4.0)/(width-8)*2)); NativeVoiceCore.slider(id,gain); caption(); }
        @Override public boolean mousePressed(Minecraft client,int mouseX,int mouseY) {
            if(!super.mousePressed(client,mouseX,mouseY)) return false;
            dragging=true; update(mouseX); return true;
        }
        @Override protected void mouseDragged(Minecraft client,int mouseX,int mouseY) {
            if(dragging) update(mouseX);
            int thumb=x+4+(int)((width-8)*gain/2);
            drawRect(thumb-2,y+1,thumb+2,y+height-1,0xffd0d0d0);
        }
        @Override public void mouseReleased(int mouseX,int mouseY) { dragging=false; }
    }
}
