package top.luotiany1.mcqq.crossplay;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Bridges the 26.2/26.3 and 26.4 screen extraction APIs without loading another adapter. */
public abstract class GalScreen extends Screen {
    private static final boolean MODERN = modern();
    private static final MethodHandle EXTRACT = extractor();
    protected GalScreen(Component title) { super(title); }

    private static boolean modern() {
        try { Screen.class.getMethod("extractRenderState", GuiGraphicsExtractor.class); return true; }
        catch (NoSuchMethodException older) { return false; }
    }
    private static MethodHandle extractor() {
        try {
            MethodType type = MODERN ? MethodType.methodType(void.class, GuiGraphicsExtractor.class)
                    : MethodType.methodType(void.class, GuiGraphicsExtractor.class, int.class, int.class, float.class);
            MethodHandle method = MethodHandles.lookup().findSpecial(Screen.class, "extractRenderState", type, GalScreen.class);
            return MODERN ? MethodHandles.dropArguments(method, 2, int.class, int.class, float.class) : method;
        } catch (ReflectiveOperationException failure) { throw new ExceptionInInitializerError(failure); }
    }
    // Each game calls its native signature. Neither overload calls the other, avoiding virtual recursion.
    public final void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        drawContents(graphics, x, y, delta);
    }
    public final void extractRenderState(GuiGraphicsExtractor graphics) {
        Minecraft client = Minecraft.getInstance();
        drawContents(graphics, (int) client.mouseHandler.getScaledXPos(client.getWindow()),
                (int) client.mouseHandler.getScaledYPos(client.getWindow()), 0F);
    }
    protected void drawContents(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        try { EXTRACT.invokeExact(this, graphics, x, y, delta); }
        catch (RuntimeException | Error failure) { throw failure; }
        catch (Throwable failure) { throw new IllegalStateException(failure); }
    }
}
