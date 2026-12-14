package top.luotiany1.mcqq.crossplay;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/** Headless, Java-only layout checks against a compiled Forge adapter. No Minecraft runtime. */
public final class MenuGridTest {
    public static void main(String[] args) throws Exception {
        String prefix = args.length == 0 ? "ForgeModernClient" : args[0];
        Class<?> grid = Class.forName("top.luotiany1.mcqq.crossplay." + prefix + "$MenuGrid");
        Constructor<?> create = grid.getDeclaredConstructor(int.class, int.class, int.class, int.class);
        Method x = grid.getDeclaredMethod("x", int.class), y = grid.getDeclaredMethod("y", int.class);
        Map<String, Field> fields = new HashMap<>();
        for (Field f : grid.getDeclaredFields()) fields.put(f.getName(), f);
        int checks = 0;
        for (int width : new int[]{240, 320, 360, 480, 640, 1280}) {
            for (int height : new int[]{180, 240, 270, 360, 480, 720}) {
                for (int count = 1; count <= 16; count++) {
                    for (int lines : new int[]{0, 1, 2, 4, 16, 2048}) {
                        Object g = create.newInstance(width,height,count,lines);
                        int w = fields.get("tileWidth").getInt(g), h = fields.get("tileHeight").getInt(g);
                        int rows = fields.get("lineCount").getInt(g);
                        int top = fields.get("top").getInt(g);
                        if (w < 60 || h < 16 || rows > lines || (lines > 0 && rows == 0) || top < 9)
                            throw new AssertionError("Grid or text is unreadable");
                        int lastX = -w, lastY = -h;
                        for (int i = 0; i < count; i++) {
                            int bx = (Integer)x.invoke(g,i), by = (Integer)y.invoke(g,i);
                            if (bx < 10 || bx + w > width - 10 || by < top + 21 + rows * 11 || by + h > height - 13)
                                throw new AssertionError("Tile overflow");
                            if (by < lastY + h && bx < lastX + w) throw new AssertionError("Tiles overlap");
                            lastX = bx;
                            lastY = by;
                        }
                        checks++;
                    }
                }
            }
        }
        System.out.println("Passed " + checks + " layouts for " + prefix);
    }
}