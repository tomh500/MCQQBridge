package top.luotiany1.mcqq.qa;

import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.Mod;

/** Title-screen check; never creates a world or connects to a server. */
@Mod("crossplay_qa")
public final class PackagedClientCheck {
    public PackagedClientCheck() {
        System.out.println("CROSSPLAY_QA_CONSTRUCTED");
        Thread worker = new Thread(() -> {
            try { Thread.sleep(15000); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
            Minecraft.getInstance().execute(this::check);
        }, "crossplay-qa");
        worker.setDaemon(true);
        worker.start();
    }
    private void check() {
        Minecraft client = Minecraft.getInstance();
        try {
            Class<?> facade = Class.forName("top.luotiany1.mcqq.crossplay.ForgeMaster");
            // Reflection enumerates the legacy lifecycle signatures, absent on modern Forge.
            Object api = MethodHandles.publicLookup().findStatic(facade, "api",
                    MethodType.methodType(Class.forName("top.luotiany1.mcqq.crossplay.GalApi"))).invoke();
            String source = facade.getProtectionDomain().getCodeSource().getLocation().toString();
            if (!source.contains("artifacts")) throw new AssertionError("Master did not load from packaged artifact: " + source);
            var events = api.getClass().getDeclaredField("events"); events.setAccessible(true);
            if (!((Map<?, ?>) events.get(api)).containsKey("galvoice:audio_v1"))
                throw new AssertionError("Voice did not register with shared Master API");
            Class<?> images = Class.forName("top.luotiany1.mcqq.images.ChatImageCore");
            if (!(Boolean) images.getMethod("available").invoke(images.getField("INSTANCE").get(null)))
                throw new AssertionError("Image renderer unavailable");
            Files.writeString(Path.of("qa-result.txt"), "PASS: packaged Forge Master/voice/images initialized; source=" + source);
            System.out.println("CROSSPLAY_QA_PASS: packaged Forge client");
        } catch (Throwable failure) {
            failure.printStackTrace();
            try { Files.writeString(Path.of("qa-result.txt"), "FAIL: " + failure); }
            catch (Exception ignored) { }
        } finally { client.stop(); }
    }
}
