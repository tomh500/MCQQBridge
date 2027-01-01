package top.luotiany1.mcqq.crossplay;

/** Bounded local IPC; game classes are not linked during agent installation. */
public final class NativeOverlay {
    private NativeOverlay() {}
    public static native void send(byte[] description);
    public static native byte[] poll();
    public static native void close();
}
