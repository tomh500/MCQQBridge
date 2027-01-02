package top.luotiany1.mcqq.qa;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** Runs after the real production resolver, before creating any graphics resources. */
public final class LoaderSelectionCheck implements PreLaunchEntrypoint {
    @Override public void onPreLaunch() {
        FabricLoader loader = FabricLoader.getInstance();
        if (!loader.isModLoaded("fabricmaster")) throw new AssertionError("Nested Master was skipped");
        long sdks = loader.getAllMods().stream().filter(mod -> mod.getMetadata().getId()
                .startsWith("mastergal_clientsdk_fabric")).count();
        if (sdks != 0) throw new AssertionError("Modern SDK selected on legacy game: " + sdks);
        if (!Boolean.getBoolean("crossplay.qa.loaderOnly")) return;
        String game = loader.getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        String result = "PASS: production Fabric resolver " + game + ", Java "
                + System.getProperty("java.specification.version") + ", nested Master, zero modern SDKs";
        try { Files.writeString(Path.of("loader-result.txt"), result); }
        catch (Exception failure) { throw new IllegalStateException(failure); }
        System.out.println("CROSSPLAY_LOADER_QA " + result);
        System.exit(0);
    }
}
