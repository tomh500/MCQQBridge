package top.luotiany1.mcqq.crossplay;

/** All measurements are scaled GUI pixels. Keep the last row centred on odd-sized menus. */
record MenuLayout(int left, int top, int width, int height, int columns, int count,
                  int buttonWidth, int buttonHeight, int header, int gap, int padding) {
    static int panelWidth(int screenWidth, int count) {
        return Math.min(screenWidth - 12, count <= 2 ? 360 : count <= 6 ? 440 : 528);
    }

    static MenuLayout measure(int screenWidth, int screenHeight, int count, int textHeight) {
        if (count < 1 || count > 16) throw new IllegalArgumentException("Invalid button count");
        int w = panelWidth(screenWidth, count);
        int gap = w < 390 ? 4 : 6;
        int padding = w < 390 ? 8 : 12;
        int cols = count <= 2 ? count : count == 4 ? 2 : count <= 9 ? 3 : 4;
        int rows = (count + cols - 1) / cols;
        int available = screenHeight - 12 - padding * 2 - (rows - 1) * gap;
        int header = Math.min(textHeight + 13, Math.max(24, available - rows * 25));
        int bh = Math.min(46, (available - header) / rows);
        int bw = (w - 2 * padding - gap * (cols - 1)) / cols;
        int h = header + padding * 2 + rows * bh + (rows - 1) * gap;
        return new MenuLayout((screenWidth - w) / 2, (screenHeight - h) / 2, w, h,
                cols, count, bw, bh, header, gap, padding);
    }

    int x(int i) {
        int rowSize = Math.min(columns, count - i / columns * columns);
        return left + (width - rowSize * buttonWidth - (rowSize - 1) * gap) / 2
                + i % columns * (buttonWidth + gap);
    }

    int y(int i) {
        return top + padding + header + i / columns * (buttonHeight + gap);
    }
}
