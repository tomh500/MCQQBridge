package top.luotiany1.mcqq.images.routing;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Select before reading newer Mixin bytecode or refmaps on old Forge. */
public final class VersionMixinPlugin implements IMixinConfigPlugin {
    private String adapter="";
    @Override public void onLoad(String mixinPackage) {
        String version=version();
        if(version.equals("1.20.1")) adapter="forge1201";
        else if(version.equals("1.21.4")) adapter="forge1214";
        else if(version.equals("1.21.11")) adapter="forge12111";
        else if(modern(version)) adapter="modern";
        if(!adapter.isEmpty()) {
            String level=adapter.equals("forge1201") ? "JAVA_17" : "JAVA_21";
            MixinEnvironment.setCompatibilityLevel(MixinEnvironment.CompatibilityLevel.valueOf(level));
        }
    }
    @Override public String getRefMapperConfig() {
        if(adapter.isEmpty() || adapter.equals("modern")) return null;
        return adapter.equals("forge1214") ? "mcqq-images-forge1214-refmap.json" : adapter+"-refmap.json";
    }
    @Override public List<String> getMixins() {
        if(adapter.isEmpty()) return Collections.emptyList();
        String prefix=adapter.equals("modern") ? "mixin." : adapter+".mixin.";
        return adapter.equals("modern") ? Arrays.asList(prefix+"ChatComponentMixin",prefix+"ChatScreenMixin",prefix+"MinecraftMixin")
                : Arrays.asList(prefix+"ChatComponentMixin",prefix+"ChatScreenMixin");
    }
    @Override public boolean shouldApplyMixin(String targetClassName,String mixinClassName) { return !adapter.isEmpty(); }
    @Override public void acceptTargets(Set<String> myTargets,Set<String> otherTargets) { }
    @Override public void preApply(String targetClassName,ClassNode targetClass,String mixinClassName,IMixinInfo mixinInfo) { }
    @Override public void postApply(String targetClassName,ClassNode targetClass,String mixinClassName,IMixinInfo mixinInfo) { }
    private static boolean modern(String version) {
        try { return Integer.parseInt(version.split("\\.")[0])>=26; }
        catch(NumberFormatException malformed) { return false; }
    }
    private static String version() {
        try {
            Class<?> loader=Class.forName("net.minecraftforge.fml.loading.FMLLoader");
            try { Object info=loader.getMethod("versionInfo").invoke(null); return String.valueOf(info.getClass().getMethod("mcVersion").invoke(info)); }
            catch(NoSuchMethodException old) { return String.valueOf(loader.getMethod("getMCVersion").invoke(null)); }
        } catch(ReflectiveOperationException noForge) {
            try { return String.valueOf(Class.forName("net.minecraftforge.versions.mcp.MCPVersion").getMethod("getMCVersion").invoke(null)); }
            catch(ReflectiveOperationException absent) { return ""; }
        }
    }
}
