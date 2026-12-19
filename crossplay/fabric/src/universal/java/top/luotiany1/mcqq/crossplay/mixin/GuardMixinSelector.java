package top.luotiany1.mcqq.crossplay.mixin;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Selects the rendering hook before Mixin loads any game-specific classes. */
public final class GuardMixinSelector implements IMixinConfigPlugin {
    @Override
    public List<String> getMixins() {
        String game = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow()
                .getMetadata().getVersion().getFriendlyString();
        return switch (game) {
            case "26.2" -> List.of("GuardHand262Mixin");
            case "26.3" -> List.of("GuardHand263Mixin");
            case "26.4", "26.4.1" -> List.of("GuardHand264Mixin");
            default -> List.of();
        };
    }

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}

    @Override
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
