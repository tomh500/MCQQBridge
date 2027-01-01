package top.luotiany1.mcqq.crossplay;

import java.util.Arrays;
import java.util.List;
import java.util.ArrayList;

public final class ForgeCanvasTest {
    public static void main(String[] args) {
        GalMenu menu = new GalMenu("Title", "Detail", Arrays.asList(
                new GalMenu.Button("Item"), new GalMenu.Button("Close")));
        List<String> calls = new ArrayList<>();
        ForgeCanvas painter = new ForgeCanvas(menu, 240) {
            public void fill(int x, int y, int w, int h, int color) {
                calls.add("fill " + w + "x" + h);
            }
            boolean image(int index, int x, int y, int size) {
                return index == 0;
            }
            void text(String value, int cx, int y, int limit, int color) {
                calls.add(value + " " + limit);
            }
        };
        painter.label(-1, 30, 6);
        painter.label(-2, 100, 6);
        painter.label(1, 230, 48);
        painter.label(0, -10, 48);
        painter.icon(0, 40, 40, 16);
        painter.icon(1, 40, 40, 16);
        painter.icon(1, 40, 40, 8);
        if (!calls.equals(Arrays.asList("Title 52", "Detail 72", "Close 20", "fill 16x16", "? 16", "fill 8x8"))) {
            throw new AssertionError(calls);
        }
    }
}
