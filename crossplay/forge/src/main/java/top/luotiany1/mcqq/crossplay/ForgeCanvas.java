package top.luotiany1.mcqq.crossplay;

/** Shared presentation rules. Only the drawing calls depend on the Minecraft version. */
abstract class ForgeCanvas implements GalCanvas.Painter {
    private final GalMenu menu;
    private final int width;

    ForgeCanvas(GalMenu menu, int width) {
        this.menu = menu;
        this.width = width;
    }

    abstract void text(String value, int centerX, int y, int limit, int color);
    abstract boolean image(int index, int x, int y, int size);

    @Override
    public void icon(int index, int x, int y, int size) {
        if (!image(index, x, y, size)) {
            fill(x, y, size, size, 0xff33485a);
            if (size >= 10) text("?", x + size / 2, y + (size - 9) / 2, size, 0xffd4ebff);
        }
    }

    @Override
    public void label(int index, int centerX, int y) {
        String value = index == -1 ? menu.title : index == -2 ? menu.content : menu.buttons.get(index).label;
        int side = Math.min(100, width / 4);
        int limit = index == -2 ? width - side - 108 : centerX <= side ? side - 8 : 88;
        limit = Math.min(limit, 2 * Math.min(centerX, width - centerX));
        if (limit > 0) text(value, centerX, y, limit, index == -2 ? 0xffc7d9e9 : 0xffffffff);
    }
}
