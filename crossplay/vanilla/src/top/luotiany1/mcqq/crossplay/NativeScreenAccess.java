package top.luotiany1.mcqq.crossplay;

public interface NativeScreenAccess {
    void installButton(String text, int x, int y, int width, int action, boolean enabled, boolean trim);
    void installSlider(int action, int x, int y, int width, double gain);
    void rebuild();
    void closeFromNative();
}
