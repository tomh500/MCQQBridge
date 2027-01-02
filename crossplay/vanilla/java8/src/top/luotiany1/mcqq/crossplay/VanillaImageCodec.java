package top.luotiany1.mcqq.crossplay;

public final class VanillaImageCodec {
    private static boolean ready;
    private VanillaImageCodec() {}
    static void initialize() throws Exception {
        LegacyNativeModules.load("MCQQImages-1.2.5.dll");
        if(decode(new byte[8])!=null) throw new IllegalStateException("Invalid image accepted");
        ready=true;
    }
    public static int[] png(byte[] data) { return ready ? decode(data) : null; }
    private static native int[] decode(byte[] data);
}
