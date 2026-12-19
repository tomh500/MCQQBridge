package top.luotiany1.mcqq.crossplay;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerQuitEvent;

/** Public entry point. The old superclass keeps pre-migration plugin casts valid. */
public final class SpigotMaster extends SpigotMasterGAL {
    private final MasterProxy proxy = new MasterProxy(this);
    private final MasterRegistry registry = new MasterRegistry(this);

    public MasterProxy proxy() { return proxy; }
    public MasterRegistry registry() { return registry; }

    @Override public void onLoad() {
        File legacy = new File(getDataFolder().getParentFile(), "SpigotMasterGAL");
        if (legacy.isDirectory() && !getDataFolder().exists()) {
            try {
                Files.move(legacy.toPath(), getDataFolder().toPath());
            } catch (IOException error) {
                throw new IllegalStateException("Cannot migrate SpigotMaster configuration", error);
            }
        }
    }

    @Override public void onEnable() {
        super.onEnable();
        proxy.enable();
        registry.enable();
    }

    @Override public void onDisable() {
        proxy.close(null);
        super.onDisable();
    }

    @EventHandler public void endSession(PlayerQuitEvent event) {
        proxy.close(event.getPlayer());
        registry.forget(event.getPlayer());
    }
}
