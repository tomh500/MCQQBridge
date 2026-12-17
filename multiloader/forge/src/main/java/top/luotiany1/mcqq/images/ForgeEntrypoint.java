package top.luotiany1.mcqq.images;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.api.distmarker.Dist;

@Mod("mcqq_images")
public final class ForgeEntrypoint {
    public ForgeEntrypoint() {
        String version = FMLLoader.versionInfo().mcVersion();
        if (!version.startsWith("1.21.4") || FMLLoader.getDist() != Dist.CLIENT) return;
        try {
            Class.forName("top.luotiany1.mcqq.images.forge1214.Forge1214Images")
                    .getMethod("initialize").invoke(null);
        } catch (ReflectiveOperationException | LinkageError error) {
            throw new IllegalStateException("Cannot initialize MCQQ Images adapter for " + version, error);
        }
    }
}
