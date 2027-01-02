package top.luotiany1.mcqq.qa;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/** Title-screen check of production JARs placed in this QA game's mods directory. */
@Mod(modid="crossplay_qa", version="1.0.0", clientSideOnly=true, acceptableRemoteVersions="*")
public final class LegacyPackagedClientCheck {
    private int ticks;
    @Mod.EventHandler public void initialize(FMLInitializationEvent event) { MinecraftForge.EVENT_BUS.register(this); }
    @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ++ticks != 150) return;
        try {
            Class<?> master = Class.forName("top.luotiany1.mcqq.crossplay.ForgeMaster");
            Object api = master.getMethod("api").invoke(null);
            String source = master.getProtectionDomain().getCodeSource().getLocation().toString();
            if (!source.contains("mods/master.jar")) throw new AssertionError("Not the production Master: " + source);
            java.lang.reflect.Field events = api.getClass().getDeclaredField("events"); events.setAccessible(true);
            if (!((Map<?, ?>) events.get(api)).containsKey("galvoice:audio_v1"))
                throw new AssertionError("Voice not registered with Master");
            java.lang.reflect.Field listeners = MinecraftForge.EVENT_BUS.getClass().getDeclaredField("listeners");
            listeners.setAccessible(true);
            boolean image = false;
            for (Object listener : ((Map<?, ?>) listeners.get(MinecraftForge.EVENT_BUS)).keySet())
                if (listener.getClass().getName().equals("top.luotiany1.mcqq.images.forge112.ChatPreviews")) image=true;
            if (!image) throw new AssertionError("Image preview listener not registered");
            result("PASS: Forge 1.12.2 production Master/voice/images initialized");
        } catch (Throwable failure) { failure.printStackTrace(); result("FAIL: " + failure); }
        finally { Minecraft.getMinecraft().shutdown(); }
    }
    private static void result(String result) {
        System.out.println("CROSSPLAY_QA " + result);
        try { Files.write(Paths.get("qa-result.txt"), result.getBytes(StandardCharsets.UTF_8)); }
        catch (Exception failure) { failure.printStackTrace(); }
    }
}
