package top.luotiany1.mcqq.qa;

import java.lang.reflect.Field;
import java.util.Map;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;

/** Title-screen checks only; this test never creates an integrated server. */
public final class BundleGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        var loader = FabricLoader.getInstance();
        for (String id : new String[] {"fabricmaster", "galvoice", "mcqq_images"}) {
            var mod = loader.getModContainer(id).orElseThrow();
            if (mod.getOrigin().getKind() != net.fabricmc.loader.api.metadata.ModOrigin.Kind.NESTED)
                throw new AssertionError(id + " did not load from the combined bundle");
        }
        int sdkCount = 0;
        for (var mod : loader.getAllMods()) {
            if (!mod.getMetadata().getId().startsWith("mastergal_clientsdk_fabric")) continue;
            if (!mod.getMetadata().getVersion().getFriendlyString().equals("0.1.12"))
                throw new AssertionError("Stale client SDK loaded");
            sdkCount++;
        }
        if (sdkCount != 1) throw new AssertionError("Expected exactly one active client SDK, got " + sdkCount);
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(client -> {
            try {
                Class<?> master = Class.forName("top.luotiany1.mcqq.crossplay.FabricMaster");
                Object api = master.getMethod("api").invoke(null);
                Field handlers = api.getClass().getDeclaredField("events");
                handlers.setAccessible(true);
                if (!((Map<?, ?>) handlers.get(api)).containsKey("galvoice:audio_v1"))
                    throw new AssertionError("Voice did not register with the shared Master endpoint");
                boolean imageReady = false;
                for (var entry : loader.getEntrypointContainers("client", ClientModInitializer.class)) {
                    if (!entry.getProvider().getMetadata().getId().equals("mcqq_images")) continue;
                    Object images = entry.getEntrypoint();
                    Field bridge = images.getClass().getDeclaredField("bridge"); bridge.setAccessible(true);
                    imageReady = bridge.get(images) != null;
                }
                if (!imageReady) throw new AssertionError("Image renderer did not initialize");
                System.out.println("CROSSPLAY_QA_PASS: combined Master, voice capability, image adapter initialized");
            } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
        });
        context.waitTicks(20);
        context.takeScreenshot("CrossplayMaster-title");
    }
}
