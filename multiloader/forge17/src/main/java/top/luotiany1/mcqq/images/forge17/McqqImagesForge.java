package top.luotiany1.mcqq.images.forge17;

import java.io.IOException;
import cpw.mods.fml.common.Loader;
import net.minecraftforge.common.MinecraftForge;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;

@Mod(modid="mcqq_images", name="MCQQ Images", version="1.2.5", acceptedMinecraftVersions="[1.7.10]", acceptableRemoteVersions="*")
public final class McqqImagesForge {
    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        if (event.getSide().isClient()) initialize(event);
    }

    public static void initialize(FMLPreInitializationEvent event) {
        try {
            MediaSource media = new MediaSource(event.getModConfigurationDirectory().toPath().resolve("mcqq-images.properties"));
            if (media.isEnabled()) { ChatPreviews previews = new ChatPreviews(media); MinecraftForge.EVENT_BUS.register(previews); cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(previews); }
        } catch (IOException | RuntimeException failure) {
            event.getModLog().warn("Could not enable QQ image previews", failure);
        }
    }
}
