package top.luotiany1.mcqq.qa;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Packaged startup check, with an explicit opt-in RPC probe through the existing development proxy. */
@Mod("crossplay_qa")
public final class PackagedClientCheck {
    private int ticks;
    public PackagedClientCheck() { NeoForge.EVENT_BUS.addListener(this::tick); }
    private void tick(ClientTickEvent.Post event) {
        if (++ticks != 150) return;
        Minecraft client = Minecraft.getInstance();
        if (System.getProperty("crossplay.qa.server") != null) {
            try { Class.forName("top.luotiany1.mcqq.qa.ConnectProbe").getMethod("start", Minecraft.class).invoke(null, client); }
            catch (Exception failure) { failure.printStackTrace(); client.stop(); }
            return;
        }
        try {
            Class<?> facade = Class.forName("top.luotiany1.mcqq.crossplay.NeoForgeMaster");
            Object api = facade.getMethod("api").invoke(null);
            String source = facade.getProtectionDomain().getCodeSource().getLocation().toString();
            if (!source.contains("artifacts")) throw new AssertionError("Master did not load from packaged artifact: " + source);
            if (!Boolean.getBoolean("crossplay.qa.basic")) {
                var events = api.getClass().getDeclaredField("events"); events.setAccessible(true);
                if (!((Map<?, ?>) events.get(api)).containsKey("galvoice:audio_v1"))
                    throw new AssertionError("Voice did not register with shared Master API");
                Class<?> images = Class.forName("top.luotiany1.mcqq.images.platform.neoforge.ChatImageCore");
                if (!(Boolean) images.getMethod("available").invoke(images.getField("INSTANCE").get(null)))
                    throw new AssertionError("Image renderer unavailable");
            }
            Files.writeString(Path.of("qa-result.txt"), "PASS: packaged NeoForge Master initialized; basic="
                    + Boolean.getBoolean("crossplay.qa.basic") + "; source=" + source);
            System.out.println("CROSSPLAY_QA_PASS: packaged NeoForge client");
        } catch (Throwable failure) {
            failure.printStackTrace();
            try { Files.writeString(Path.of("qa-result.txt"), "FAIL: " + failure); }
            catch (Exception ignored) { }
        } finally { client.stop(); }
    }
}
