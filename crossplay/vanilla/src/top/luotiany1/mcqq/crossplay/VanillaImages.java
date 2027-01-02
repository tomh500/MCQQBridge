package top.luotiany1.mcqq.crossplay;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import top.luotiany1.mcqq.images.ChatImageCore;

public final class VanillaImages {
    private static boolean ready;
    private VanillaImages() {}
    static void initialize() throws Exception {
        if (!ChatImageCore.INSTANCE.available()) throw new IllegalStateException("Chat fields unavailable");
        VanillaImageCodec.initialize();
        ready = true;
        VanillaModules.installed("mcqq-images", "1.2.5", "jni-java");
    }
    public static Object prepare(Object message) { return ready ? ChatImageCore.INSTANCE.prepare((Component) message) : message; }
    public static void render(Object graphics) { if (ready) ChatImageCore.INSTANCE.render((GuiGraphicsExtractor) graphics); }
    public static void viewer(Object graphics) { if (ready) ChatImageCore.INSTANCE.renderViewer((GuiGraphicsExtractor) graphics); }
    public static boolean click(Object event) {
        if (!ready) return false;
        var mouse = (MouseButtonEvent) event;
        return ChatImageCore.INSTANCE.click(mouse.x(), mouse.y(), mouse.button());
    }
    public static boolean key(Object event) {
        return ready && ChatImageCore.INSTANCE.isEscape(((KeyEvent) event).key()) && ChatImageCore.INSTANCE.dismissViewer();
    }
    public static boolean scroll(double x, double y, double vertical) { return ready && ChatImageCore.INSTANCE.scrollViewer(x, y, vertical); }
    public static boolean release(Object screen) { return ready && screen instanceof ChatScreen && ChatImageCore.INSTANCE.releaseViewer(); }
    public static void closeViewer() { if (ready) ChatImageCore.INSTANCE.closeViewer(); }
    public static void reset() { if (ready) ChatImageCore.INSTANCE.clear(); }
}
