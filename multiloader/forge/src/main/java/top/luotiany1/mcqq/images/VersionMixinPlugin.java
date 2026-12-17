package top.luotiany1.mcqq.images;

import java.util.List;
import java.util.Set;
import net.minecraftforge.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Selects the API-specific chat hooks before Mixin resolves their target classes. */
public final class VersionMixinPlugin implements IMixinConfigPlugin {
    private boolean forge1214;

    @Override public void onLoad(String mixinPackage) {
        forge1214 = FMLLoader.versionInfo().mcVersion().startsWith("1.21.4");
    }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return mixinClassName.startsWith("top.luotiany1.mcqq.images.forge1214.") == forge1214;
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
}
