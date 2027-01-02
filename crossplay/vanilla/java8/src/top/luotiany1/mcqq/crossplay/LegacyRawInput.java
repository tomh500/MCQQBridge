package top.luotiany1.mcqq.crossplay;

import top.luotiany1.rawinput.NativeControl;

final class LegacyRawInput {
    private static boolean loaded, registered;
    private LegacyRawInput() {}
    static void initialize() throws Exception {
        LegacyNativeModules.load("MCRawInput-0.3.2.dll");
        loaded=true;
        System.setProperty("vanillamaster.rawinput","pending");
    }
    static void tick() {
        if(!loaded) return;
        boolean installed=NativeControl.installed();
        if(installed && !registered) { VanillaModules.installed("rawinput","0.3.2","jni"); registered=true; }
        if(!installed && registered) { VanillaModules.uninstalled("rawinput"); registered=false; }
        System.setProperty("vanillamaster.rawinput",installed ? "ready" : "pending");
    }
    static boolean installed() { return loaded && NativeControl.installed(); }
    static boolean enabled() { return loaded && NativeControl.enabled(); }
    static void toggle() { if(installed()) NativeControl.setEnabled(!NativeControl.enabled()); }
    static void close() { if(loaded) NativeControl.stop(); }
}
