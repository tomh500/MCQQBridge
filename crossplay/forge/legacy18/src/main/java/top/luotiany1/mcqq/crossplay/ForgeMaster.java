package top.luotiany1.mcqq.crossplay;

import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;

@Mod(modid = ForgeMaster.MOD_ID, name = "ForgeMaster", version = ForgeMaster.VERSION,
        acceptedMinecraftVersions = "[1.8.9]", clientSideOnly = true, acceptableRemoteVersions = "*")
public final class ForgeMaster {
    public static final String MOD_ID = "forgemaster";
    public static final String VERSION = "0.3.17";

    private static final ForgeClient CLIENT = new ForgeLegacyClient();

    public static GalApi<Minecraft> api() {
        return CLIENT.api();
    }

    public static GalEventApi<Minecraft> events() {
        return CLIENT.events();
    }

    public static void onSessionClosed(Consumer<Minecraft> listener) {
        CLIENT.onSessionClosed(listener);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        CLIENT.start();
    }
}
