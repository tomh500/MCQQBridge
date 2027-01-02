package top.luotiany1.mcqq.images.forge116;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import java.lang.reflect.Field;
import java.net.URI;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.AbstractGui;
import net.minecraft.client.gui.ChatLine;
import net.minecraft.client.gui.NewChatGui;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.player.ChatVisibility;
import net.minecraft.util.IReorderingProcessor;
import net.minecraft.util.text.*;
import net.minecraft.util.text.event.ClickEvent;
import net.minecraftforge.client.event.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import org.lwjgl.opengl.GL11;

/** Forge 36 MatrixStack rendering over the real wrapped/styled chat lines. */
final class ChatPreviews {
    private static final int ROWS = 7;
    private final Minecraft client = Minecraft.getInstance();
    private final MediaSource media;
    private final PreviewCache cache;
    private final Field trimmed = ObfuscationReflectionHelper.findField(NewChatGui.class, "field_146253_i");
    private final Field scrollbar = ObfuscationReflectionHelper.findField(NewChatGui.class, "field_146250_j");
    private final String prefix = "mcqq-image:" + UUID.randomUUID() + '/';
    private final Map<String, URI> markers = new LinkedHashMap<>();
    private final List<Hit> hits = new ArrayList<>();
    private Object world;
    private long nextMarker;
    private int originX, originY;
    private URI enlarged;
    ChatPreviews(MediaSource media) { this.media = media; cache = new PreviewCache(media); }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void receive(ClientChatReceivedEvent event) {
        resetWorld(); if (!canPreview() || event.getType() == ChatType.GAME_INFO) return;
        List<URI> links = new ArrayList<>();
        event.getMessage().visit((style, text) -> {
            ClickEvent click = style.getClickEvent();
            if (links.size() < 8 && (text.contains("[图片]") || text.contains("[表情包]")) && click != null && click.getAction() == ClickEvent.Action.OPEN_URL) {
                URI uri = media.trustedLink(click.getValue()); if (uri != null) links.add(uri);
            }
            return Optional.empty();
        }, Style.EMPTY);
        if (links.isEmpty()) return;
        IFormattableTextComponent message = new StringTextComponent("").append(event.getMessage().copy());
        for (URI link : links) {
            while (markers.size() >= 800) markers.remove(markers.keySet().iterator().next());
            String id = prefix + nextMarker++ + '/'; markers.put(id, link);
            for (int row = 0; row < ROWS; row++) {
                message.append(new StringTextComponent("\n"));
                message.append(new StringTextComponent("\u00a0").setStyle(Style.EMPTY.withInsertion(id + row)));
            }
        }
        event.setMessage(message);
    }
    private void resetWorld() {
        if (world == client.level) return;
        world = client.level; enlarged = null; markers.clear(); hits.clear(); cache.clear();
    }
    private boolean canPreview() { return world != null && client.options.chatLinks && client.options.chatVisibility != ChatVisibility.HIDDEN; }
    @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        resetWorld(); if (!(client.screen instanceof ChatScreen) || !canPreview()) { enlarged = null; hits.clear(); }
        if (!client.options.chatLinks) cache.clear();
    }
    @SubscribeEvent(priority = EventPriority.LOWEST) public void origin(RenderGameOverlayEvent.Chat event) {
        originX = event.getPosX() + 2; originY = event.getPosY() + 8;
    }
    @SubscribeEvent public void drawChat(RenderGameOverlayEvent.Post event) throws IllegalAccessException {
        if (event.getType() != RenderGameOverlayEvent.ElementType.CHAT) return;
        hits.clear(); if (!canPreview() || client.options.hideGui || markers.isEmpty()) return;
        NewChatGui chat = client.gui.getChat(); double scale = chat.getScale();
        if (scale <= 0) return;
        int page = chat.getLinesPerPage(), lineHeight = Math.max(1, (int)(9 * (client.options.chatLineSpacing + 1)));
        int width = (int)Math.ceil(chat.getWidth() / scale), scroll = scrollbar.getInt(chat), ticks = client.gui.getGuiTicks();
        boolean open = client.screen instanceof ChatScreen;
        @SuppressWarnings("unchecked") List<ChatLine<IReorderingProcessor>> lines = (List<ChatLine<IReorderingProcessor>>)trimmed.get(chat);
        Map<String, Block> blocks = new LinkedHashMap<>();
        for (int visible = 0; visible < page && visible + scroll < lines.size(); visible++) {
            ChatLine<IReorderingProcessor> line = lines.get(visible + scroll); int age = ticks - line.getAddedTime();
            if (!open && age >= 200) continue;
            final int rowIndex = visible;
            line.getMessage().accept((index, style, codepoint) -> {
                String marker = style.getInsertion();
                if (marker != null && marker.startsWith(prefix) && marker.length() > prefix.length()) {
                    String id = marker.substring(0, marker.length() - 1); URI uri = markers.get(id);
                    int row = marker.charAt(marker.length() - 1) - '0';
                    if (uri != null && row >= 0 && row < ROWS && !blocks.containsKey(id)) blocks.put(id, new Block(uri, rowIndex - (ROWS - 1 - row), age));
                }
                return true;
            });
        }
        if (blocks.isEmpty()) return;
        Set<URI> visible = new HashSet<>(); for (Block block : blocks.values()) visible.add(block.uri);
        int[] previous = new int[4]; boolean oldClip = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST); GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, previous);
        double pixels = client.getWindow().getGuiScale();
        int left = Math.max(0, (int)(originX * pixels)), bottom = Math.max(0, client.getWindow().getHeight() - (int)(originY * pixels));
        int right = Math.min(client.getWindow().getWidth(), left + (int)Math.ceil(width * scale * pixels));
        int top = Math.min(client.getWindow().getHeight(), bottom + (int)Math.ceil(page * lineHeight * scale * pixels));
        RenderSystem.enableScissor(left, bottom, Math.max(0, right - left), Math.max(0, top - bottom));
        MatrixStack matrix = event.getMatrixStack(); matrix.pushPose(); matrix.translate(originX, originY, 0); matrix.scale((float)scale, (float)scale, 1);
        try {
            for (Block block : blocks.values()) {
                PreviewCache.Preview preview = cache.request(block.uri, visible);
                if (preview == null || !preview.ready()) continue;
                int y = -(block.bottomRow + ROWS) * lineHeight + 2;
                float fade = Math.max(0, Math.min(1, (1 - block.age / 200f) * 10));
                float alpha = (float)((open ? 1 : fade * fade) * (client.options.chatOpacity * .9 + .1));
                double fit = Math.min(Math.min(110, width) / (double)preview.width(), (ROWS * lineHeight - 4) / (double)preview.height());
                int w = Math.max(1, (int)(preview.width() * fit)), h = Math.max(1, (int)(preview.height() * fit));
                draw(matrix, preview, 0, y, w, h, alpha);
                int hitTop = (int)Math.floor(originY + Math.max(y, -page * lineHeight) * scale), hitBottom = (int)Math.ceil(originY + Math.min(0, y + h) * scale);
                if (open && hitBottom > hitTop) hits.add(new Hit(block.uri, originX, hitTop, originX + (int)Math.ceil(w * scale), hitBottom));
            }
        } finally {
            matrix.popPose();
            if (oldClip) RenderSystem.enableScissor(previous[0], previous[1], previous[2], previous[3]); else RenderSystem.disableScissor();
        }
    }
    private static void draw(MatrixStack matrix, PreviewCache.Preview preview, int x, int y, int width, int height, float alpha) {
        preview.bind(); RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc(); RenderSystem.color4f(1, 1, 1, alpha);
        try { AbstractGui.blit(matrix, x, y, width, height, 0f, 0f, preview.width(), preview.height(), preview.width(), preview.height()); }
        finally { RenderSystem.color4f(1, 1, 1, 1); RenderSystem.disableBlend(); }
    }
    @SubscribeEvent public void click(GuiScreenEvent.MouseClickedEvent.Pre event) {
        if (!(event.getGui() instanceof ChatScreen) || !canPreview() || event.getButton() != 0) return;
        if (enlarged != null) { enlarged = null; event.setCanceled(true); return; }
        for (Hit hit : hits) if (event.getMouseX() >= hit.left && event.getMouseX() < hit.right && event.getMouseY() >= hit.top && event.getMouseY() < hit.bottom) {
            enlarged = hit.uri; event.setCanceled(true); return;
        }
    }
    @SubscribeEvent public void key(GuiScreenEvent.KeyboardKeyPressedEvent.Pre event) {
        if (enlarged != null && event.getGui() instanceof ChatScreen && event.getKeyCode() == 256) { enlarged = null; event.setCanceled(true); }
    }
    @SubscribeEvent public void viewer(GuiScreenEvent.DrawScreenEvent.Post event) {
        if (enlarged == null || !(event.getGui() instanceof ChatScreen) || !canPreview()) return;
        PreviewCache.Preview preview = cache.get(enlarged); if (preview == null || !preview.ready()) { enlarged = null; return; }
        int width = event.getGui().width, height = event.getGui().height;
        double fit = Math.min(Math.max(1, width - 24) / (double)preview.width(), Math.max(1, height - 32) / (double)preview.height());
        int w = Math.max(1, (int)(preview.width() * fit)), h = Math.max(1, (int)(preview.height() * fit));
        AbstractGui.fill(event.getMatrixStack(), 0, 0, width, height, 0xcc000000);
        draw(event.getMatrixStack(), preview, (width - w) / 2, (height - h) / 2, w, h, 1);
    }
    private static final class Block {
        final URI uri; final int bottomRow, age;
        Block(URI uri, int bottomRow, int age) { this.uri = uri; this.bottomRow = bottomRow; this.age = age; }
    }
    private static final class Hit {
        final URI uri; final int left, top, right, bottom;
        Hit(URI uri, int left, int top, int right, int bottom) { this.uri = uri; this.left = left; this.top = top; this.right = right; this.bottom = bottom; }
    }
}
