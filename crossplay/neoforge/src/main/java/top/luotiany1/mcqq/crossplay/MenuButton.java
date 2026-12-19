package top.luotiany1.mcqq.crossplay;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/** Standard button input, focus and narration with a resource-pack icon when available. */
final class MenuButton extends Button {
    private final Font font;
    private final Identifier icon, card, hover;
    private static Identifier sibling(Minecraft client, String path, String name) {
        int split=path.lastIndexOf('/');
        if (split<0) return null;
        Identifier id=Identifier.parse("minecraft:"+path.substring(0,split+1)+name+".png");
        return client.getResourceManager().getResource(id).isPresent()?id:null;
    }
    private final List<FormattedCharSequence> lines;
    private final boolean stacked;

    static Identifier icon(Minecraft client, String texture) {
        if (texture.isEmpty()) return null;
        Identifier path = Identifier.tryParse("minecraft:" + (texture.endsWith(".png") ? texture : texture + ".png"));
        return path != null && client.getResourceManager().getResource(path).isPresent() ? path : null;
    }

    MenuButton(Minecraft client, GalMenu.Button entry, MenuLayout layout, int index, OnPress pressed) {
        super(layout.x(index), layout.y(index), layout.buttonWidth(), layout.buttonHeight(),
                Component.literal(entry.label), pressed, DEFAULT_NARRATION);
        font = client.font;
        icon = icon(client, entry.texture);
        card=sibling(client,entry.texture,"card");
        hover=sibling(client,entry.texture,"hover");
        stacked = icon != null && getWidth() < 101 && getHeight() >= 38;
        int labelWidth = getWidth() - (icon == null || stacked ? 8 : 32);
        var wrapped = font.split(getMessage(), Math.max(8, labelWidth));
        int cap = stacked || getHeight() < 23 ? 1 : 2;
        if (wrapped.size() > cap) setTooltip(Tooltip.create(getMessage()));
        lines = wrapped.subList(0, Math.min(cap, wrapped.size()));
    }

    protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) { draw(g); }
    protected void extractContents(GuiGraphicsExtractor g) { draw(g); }
    private void draw(GuiGraphicsExtractor g) {
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        boolean selected = isHovered() || isFocused();
        g.fill(x, y, x + w, y + h, selected ? 0xFF56E0C4 : 0xFF324B69);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, selected ? 0xFF194B56 : 0xFF1C3351);
        Identifier face=selected?hover:card;
        if (face!=null) g.blit(face,x,y,x+w,y+h,0F,1F,0F,1F);
        int center = x + w / 2, labelY = y + (h - lines.size() * 10) / 2 + 1;
        if (icon != null) {
            int ix = stacked ? center - 10 : x + 5;
            int iy = y + (h - (stacked ? 32 : 20)) / 2;
            g.blit(icon, ix, iy, ix + 20, iy + 20, 0F, 1F, 0F, 1F);
            if (stacked) labelY = iy + 23;
            else center += 12;
        }
        for (var line : lines) {
            g.centeredText(font, line, center, labelY, 0xFFFFFFFF);
            labelY += 10;
        }
    }
}
