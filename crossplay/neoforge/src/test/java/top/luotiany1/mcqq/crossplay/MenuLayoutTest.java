package top.luotiany1.mcqq.crossplay;

/** Standalone test. No client, server, or game libraries needed. */
public final class MenuLayoutTest {
    public static void main(String[] args) {
        int runs = 0;
        for (int w : new int[]{256, 320, 390, 426, 512, 640, 854, 1920}) {
            for (int h : new int[]{180, 200, 240, 270, 360, 480, 1080}) {
                for (int entries = 1; entries <= 16; entries++) {
                    for (int text : new int[]{11, 21, 31, 52}) {
                        var panel = MenuLayout.measure(w, h, entries, text);
                        if (panel.left() < 0 || panel.top() < 0 || panel.width() + panel.left() > w
                                || panel.height() + panel.top() > h) throw new AssertionError(panel);
                        for (int i = 0; i < entries; i++) {
                            if (panel.x(i) < panel.left() + panel.padding()
                                    || panel.x(i) + panel.buttonWidth() > panel.left() + panel.width() - panel.padding()
                                    || panel.y(i) + panel.buttonHeight() > panel.top() + panel.height() - panel.padding()
                                    || panel.buttonHeight() < 20 || panel.buttonWidth() < 50) throw new AssertionError(panel);
                            if (i > 0 && panel.x(i) < panel.x(i - 1) + panel.buttonWidth()
                                    && panel.y(i) < panel.y(i - 1) + panel.buttonHeight()) throw new AssertionError(panel);
                        }
                        runs++;
                    }
                }
            }
        }
        System.out.println("Verified " + runs + " menu layouts");
    }
}