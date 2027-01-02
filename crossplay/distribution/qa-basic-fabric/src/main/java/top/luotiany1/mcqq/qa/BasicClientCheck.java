package top.luotiany1.mcqq.qa;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

/** Loads only the production Master bundle; no server or world is created. */
public final class BasicClientCheck implements ClientModInitializer {
    private int ticks;
    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (++ticks != 150) return;
            try {
                Class<?> facade = Class.forName("top.luotiany1.mcqq.crossplay.FabricMaster");
                Object api = facade.getMethod("api").invoke(null);
                if (!api.getClass().getName().contains("fabriccompat"))
                    throw new AssertionError("Basic adapter not selected: " + api.getClass());
                var origin = FabricLoader.getInstance().getModContainer("fabricmaster").orElseThrow().getOrigin();
                if (origin.getKind() != net.fabricmc.loader.api.metadata.ModOrigin.Kind.NESTED)
                    throw new AssertionError("Master did not load from nested production bundle");
                Files.writeString(Path.of("qa-result.txt"), "PASS: packaged Fabric 1.19.4 basic adapter initialized");
                System.out.println("CROSSPLAY_QA_PASS: packaged Fabric basic adapter");
            } catch (Throwable failure) {
                failure.printStackTrace();
                try { Files.writeString(Path.of("qa-result.txt"), "FAIL: " + failure); }
                catch (Exception ignored) { }
            } finally { client.stop(); }
        });
    }
}
