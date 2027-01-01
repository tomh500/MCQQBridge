package top.luotiany1.mcqq.crossplay;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

final class ForgeMasterMenu extends GuiScreen {
    private static final int COLUMNS = 4;
    private static final int GAP = 4;
    private final int id;
    private final GalMenu menu;
    private final GalCanvas.View view;
    private boolean replied;
    private final java.util.Map<net.minecraft.util.ResourceLocation, Boolean> available = new java.util.HashMap<>();

    ForgeMasterMenu(int id, GalMenu menu) {
        this.id = id;
        this.menu = menu;
        this.view = menu.canvas == null ? null : new GalCanvas.View(menu.canvas);
    }

    @Override
    public void initGui() {
        if (view != null) return;
        int buttonWidth = Math.min(140, (width - 16 - (COLUMNS - 1) * GAP) / COLUMNS);
        int left = (width - COLUMNS * buttonWidth - (COLUMNS - 1) * GAP) / 2;
        int top = Math.max(58, (height - 4 * 24) / 2);
        for (int index = 0; index < menu.buttons.size(); index++) {
            String label = fontRenderer.trimStringToWidth(menu.buttons.get(index).label, buttonWidth - 8);
            buttonList.add(new GuiButton(index, left + index % COLUMNS * (buttonWidth + GAP),
                    top + index / COLUMNS * 24, buttonWidth, 20, label));
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        if (view != null) {
            view.render(width, height, mouseX, mouseY, new ForgeCanvas(menu, width) {
                public void fill(int x, int y, int w, int h, int color) {
                    drawRect(x, y, x + w, y + h, color);
                }
                boolean image(int index, int x, int y, int size) {
                    String path = menu.buttons.get(index).texture;
                    if (path.isEmpty()) return false;
                    if (!path.endsWith(".png")) path += ".png";
                    if (!has(path)) return false;
                    drawArt(path, x, y, size, size);
                    return true;
                }
                void text(String value, int x, int y, int limit, int color) {
                    drawCenteredString(fontRenderer, fontRenderer.trimStringToWidth(value, limit), x, y, color);
                }
            });
            return;
        }
        String first = menu.buttons.get(0).texture;
        String folder = first.substring(0,first.lastIndexOf('/')+1);
        boolean skin = !folder.isEmpty() && has(folder+"card.png") && has(folder+"banner.png");
        if (skin) {
            int span = Math.min(width - 8, 580);
            drawArt(folder+"panel.png",(width-span)/2,4,span,Math.max(146,height/2+52));
            drawArt(folder+"banner.png",(width-span)/2+3,7,span-6,46);
        }
        drawCenteredString(fontRenderer, menu.title, width / 2, 16, 0xFFFFFF);
        drawCenteredString(fontRenderer, fontRenderer.trimStringToWidth(menu.content, width - 16),
                width / 2, 36, 0xC8C8C8);
        super.drawScreen(mouseX, mouseY, partialTicks);
        // Optional resource-pack artwork. Keep the native button and its hit box.
        for (int i = 0; i < buttonList.size(); i++) {
            String path = menu.buttons.get(i).texture;
            if (path.isEmpty()) continue;
            net.minecraft.util.ResourceLocation icon = new net.minecraft.util.ResourceLocation(
                    path.endsWith(".png") ? path : path + ".png");
            if (!available.containsKey(icon)) {
                try (java.io.InputStream stream = mc.getResourceManager().getResource(icon).getInputStream()) {
                    available.put(icon, true);
                } catch (java.io.IOException missing) {
                    available.put(icon, false);
                }
            }
            if (!available.get(icon)) continue;
            GuiButton b = (GuiButton) buttonList.get(i);
            if (skin) {
                int x=b.x + 0, y=b.y + 0;
                boolean hot=mouseX>=x && mouseX<x+b.width && mouseY>=y && mouseY<y+20;
                drawArt(folder+(hot?"hover.png":"card.png"),x,y,b.width,20);
                drawArt(path,x+3,y+2,16,16);
                drawCenteredString(fontRenderer,fontRenderer.trimStringToWidth(menu.buttons.get(i).label,b.width-26),
                        x+(b.width+14)/2,y+6,0xF3FCFF);
                continue;
            }
            int w = Math.min(60, b.width - 4);
            net.minecraft.client.renderer.GlStateManager.color(1, 1, 1, 1);
            mc.getTextureManager().bindTexture(icon);
            drawModalRectWithCustomSizedTexture(b.x + (b.width - w) / 2, b.y + 2,
                    0, 0, w, 16, w, 16);
        }
    }

    @Override
    public void handleMouseInput() throws java.io.IOException {
        super.handleMouseInput();
        int wheel = org.lwjgl.input.Mouse.getEventDWheel();
        if (view != null && wheel != 0) {
            int x = org.lwjgl.input.Mouse.getEventX() * width / mc.displayWidth;
            int y = height - org.lwjgl.input.Mouse.getEventY() * height / mc.displayHeight - 1;
            view.scroll(x, y, Integer.signum(wheel));
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) throws java.io.IOException {
        if (view == null) super.mouseClicked(x, y, button);
        else if (button == 0) view.press(x, y);
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (view == null) super.mouseClickMove(x, y, button, elapsed);
        else if (button == 0) view.drag(x, y);
    }

    @Override
    protected void mouseReleased(int x, int y, int button) {
        if (view == null) super.mouseReleased(x, y, button);
        else if (button == 0) {
            int index = view.release(x, y);
            if (index >= 0 && index < menu.buttons.size()) {
                reply(index);
                mc.displayGuiScreen(null);
            }
        }
    }

    private boolean has(String path) {
        net.minecraft.util.ResourceLocation id=new net.minecraft.util.ResourceLocation(path);
        if (!available.containsKey(id)) {
            try (java.io.InputStream stream=mc.getResourceManager().getResource(id).getInputStream()) {
                available.put(id,true);
            } catch (java.io.IOException missing) { available.put(id,false); }
        }
        return available.get(id);
    }

    private void drawArt(String path,int x,int y,int w,int h) {
        if(!has(path)) return;
        net.minecraft.client.renderer.GlStateManager.color(1,1,1,1);
        mc.getTextureManager().bindTexture(new net.minecraft.util.ResourceLocation(path));
        drawModalRectWithCustomSizedTexture(x,y,0,0,w,h,w,h);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        reply(button.id);
        mc.displayGuiScreen(null);
    }

    @Override
    public void onGuiClosed() {
        reply(GalMenu.CLOSED);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private void reply(int selected) {
        if (!replied) {
            replied = true;
            ForgeMaster.api().sendEvent(mc, "mastergal:menu_result", GalMenu.encodeResult(id, selected));
        }
    }
}
