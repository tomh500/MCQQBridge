package top.luotiany1.mcqq.images.forge116;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.loading.FMLPaths;

/** Invoked by the common Forge bootstrap after selecting Forge 36. */
public final class Forge116Images {
    private static boolean initialized;
    private Forge116Images() { }
    public static synchronized void initialize() {
        if (initialized) return;
        try {
            MediaSource media = new MediaSource(FMLPaths.CONFIGDIR.get().resolve("mcqq-images.properties"));
            if (media.isEnabled()) MinecraftForge.EVENT_BUS.register(new ChatPreviews(media));
            initialized = true;
        } catch (Exception failure) { throw new IllegalStateException("Could not initialize Forge 1.16.5 chat images", failure); }
    }
}
