package top.luotiany1.mcqq.qa;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.fabricmc.loader.api.FabricLoader;

/** Loads only the production Master bundle; no server or world is created. */
public final class BasicClientCheck implements ClientModInitializer {
    @Override public void onInitializeClient() {
        Thread worker = new Thread(() -> {
            try { Thread.sleep(15000); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
            Minecraft.getInstance().execute(this::check);
        }, "crossplay-basic-qa");
        worker.setDaemon(true);
        worker.start();
    }
    private void check() {
        Minecraft client = Minecraft.getInstance();
        if (System.getProperty("crossplay.qa.server") != null) {
            try { Class.forName("top.luotiany1.mcqq.qa.ConnectProbe").getMethod("start", Minecraft.class).invoke(null, client); }
            catch (Exception failure) { failure.printStackTrace(); client.stop(); }
            return;
        }
        try {
            Class<?> facade = Class.forName("top.luotiany1.mcqq.crossplay.FabricMaster");
            Object api = facade.getMethod("api").invoke(null);
            if (FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion()
                    .getFriendlyString().equals("1.19.4") && !api.getClass().getName().contains("fabriccompat"))
                throw new AssertionError("Basic adapter not selected: " + api.getClass());
            var origin = FabricLoader.getInstance().getModContainer("fabricmaster").orElseThrow().getOrigin();
            if (origin.getKind() != net.fabricmc.loader.api.metadata.ModOrigin.Kind.NESTED)
                throw new AssertionError("Master did not load from nested production bundle");
            Files.writeString(Path.of("qa-result.txt"), "PASS: packaged Fabric adapter initialized");
            System.out.println("CROSSPLAY_QA_PASS: packaged Fabric basic adapter");
        } catch (Throwable failure) {
            failure.printStackTrace();
            try { Files.writeString(Path.of("qa-result.txt"), "FAIL: " + failure); }
            catch (Exception ignored) { }
        } finally { client.stop(); }
    }
}
