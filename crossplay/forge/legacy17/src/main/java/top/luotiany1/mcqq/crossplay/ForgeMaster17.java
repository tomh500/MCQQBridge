package top.luotiany1.mcqq.crossplay;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.network.NetworkCheckHandler;
import cpw.mods.fml.relauncher.Side;
import java.util.Map;

@Mod(modid="forgemaster", name="ForgeMaster", version="0.3.21",
        acceptedMinecraftVersions="[1.7.10]", acceptableRemoteVersions="*")
public final class ForgeMaster17 {
    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        if (event.getSide().isClient()) Legacy17Client.start();
        else Legacy17Server.start();
    }

    @NetworkCheckHandler
    public boolean remote(Map<String,String> mods, Side remote) {
        return mods.containsKey("forgemaster");
    }
}
