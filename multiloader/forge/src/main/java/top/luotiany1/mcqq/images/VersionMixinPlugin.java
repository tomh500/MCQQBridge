package top.luotiany1.mcqq.images;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Selects the API-specific chat hooks before Mixin resolves their target classes. */
public final class VersionMixinPlugin implements IMixinConfigPlugin {
    private String selected;

    @Override public void onLoad(String mixinPackage) {
        selected = select(gameVersion());
    }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String root = "top.luotiany1.mcqq.images.";
        for (String adapter : new String[] {"forge116", "forge1201", "forge1214", "forge12111"})
            if (mixinClassName.startsWith(root + adapter + ".")) return adapter.equals(selected);
        return "modern".equals(selected);
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }

    static String select(String version) {
        if (version.equals("1.16.5")) return "forge116";
        if (version.equals("1.20.1")) return "forge1201";
        if (version.equals("1.21.4")) return "forge1214";
        if (version.equals("1.21.11")) return "forge12111";
        return version.startsWith("26.") ? "modern" : "unsupported";
    }
    private static String gameVersion() {
        try {
            Class<?> loader = Class.forName("net.minecraftforge.fml.loading.FMLLoader");
            try {
                Object info = loader.getMethod("versionInfo").invoke(null);
                return String.valueOf(info.getClass().getMethod("mcVersion").invoke(info));
            } catch (NoSuchMethodException oldLoader) {
                return String.valueOf(loader.getMethod("getMCVersion").invoke(null));
            }
        } catch (ReflectiveOperationException unavailable) {
            try { return String.valueOf(Class.forName("net.minecraftforge.versions.mcp.MCPVersion").getMethod("getMCVersion").invoke(null)); }
            catch (ReflectiveOperationException missing) { throw new IllegalStateException("Cannot identify Forge Minecraft version", missing); }
        }
    }
}
