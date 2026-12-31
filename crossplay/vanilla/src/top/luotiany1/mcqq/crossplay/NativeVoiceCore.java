package top.luotiany1.mcqq.crossplay;

/** JNI ABI shared by the loader-independent C++ voice/UI module. */
public final class NativeVoiceCore {
    private NativeVoiceCore() {}
    public static native void initialize(String settingsFile);
    public static native void tick(int flags, String playerId, String playerName);
    public static native void receive(byte[] packet, String playerId, boolean available);
    public static native void draw(Object graphics, int width, int height);
    public static native void reset();
    public static native void requestSettings();
    public static native void close();
    public static native void buildUi(Object screen, int width, int height);
    public static native void drawUi(Object graphics, int width);
    public static native void action(int action);
    public static native void slider(int action, double gain);
    public static native String sliderLabel(int action, double gain);
    public static native boolean saveSettings();
    public static native byte[] encode(short[] pcm);
    public static native short[] decode(byte[] audio);
}
