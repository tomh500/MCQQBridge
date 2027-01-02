package top.luotiany1.mcqq.images.bootstrap;

import top.luotiany1.mcqq.launcher.PlatformBridge;

public final class ForgeEntrypoint {
    private ForgeEntrypoint() {}
    public static void initialize(String forge) {
        if (forge.startsWith("36.")) {
            PlatformBridge.call("top.luotiany1.mcqq.images.forge116.Forge116Images", "initialize", new Class<?>[0]);
            return;
        }
        if (forge.startsWith("47.")) {
            PlatformBridge.call("top.luotiany1.mcqq.images.forge1201.Forge1201Images", "initialize", new Class<?>[0]);
            return;
        }
        if (forge.startsWith("61.")) {
            PlatformBridge.call("top.luotiany1.mcqq.images.forge12111.Forge12111Images", "initialize", new Class<?>[0]);
            return;
        }
        if (forge.startsWith("54.")) {
            PlatformBridge.call("top.luotiany1.mcqq.images.forge1214.Forge1214Images", "initialize", new Class<?>[0]);
            return;
        }
        PlatformBridge.create("top.luotiany1.mcqq.images.ForgeEntrypoint", new Class<?>[0]);
    }
}
