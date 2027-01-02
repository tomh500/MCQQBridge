package top.luotiany1.mcqq.images.forge112;

import java.io.IOException;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

@Mod(modid = "mcqq_images", name = "MCQQ Images", version = "1.2.5",
    acceptedMinecraftVersions = "[1.8],[1.8.8],[1.8.9],[1.12.2]", acceptableRemoteVersions = "*", clientSideOnly = true)
public final class McqqImagesForge {
    public McqqImagesForge() {
        try {
            Class<?> forge = Class.forName("net.minecraftforge.versions.forge.ForgeVersion");
            String version = (String) forge.getMethod("getVersion").invoke(null);
            Class.forName("top.luotiany1.mcqq.images.bootstrap.ForgeEntrypoint")
                    .getMethod("initialize", String.class).invoke(null, version);
        } catch (ClassNotFoundException legacy) {
            // Old FML initializes the adapter through preInit.
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not initialize Forge QQ image adapter", failure);
        }
    }
    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        try {
            // MC_VERSION is a compile-time constant, so read it from the active Forge.
            String game = (String) Loader.class.getField("MC_VERSION").get(null);
            if ("1.12.2".equals(game)) {
                initialize(event);
            } else {
                String adapterName = "top.luotiany1.mcqq.images.forge" + game.replace(".", "") + ".McqqImagesForge";
                Class<?> adapter = Class.forName(adapterName);
                adapter.getMethod("initialize", FMLPreInitializationEvent.class).invoke(null, event);
            }
        } catch (ReflectiveOperationException failure) {
            event.getModLog().warn("Could not initialize legacy Forge QQ image previews", failure);
        }
    }

    public static void initialize(FMLPreInitializationEvent event) {
        try {
            MediaSource media = new MediaSource(event.getModConfigurationDirectory().toPath().resolve("mcqq-images.properties"));
            if (media.isEnabled()) MinecraftForge.EVENT_BUS.register(new ChatPreviews(media));
        } catch (IOException | RuntimeException failure) {
            event.getModLog().warn("Could not enable QQ image previews", failure);
        }
    }
}
