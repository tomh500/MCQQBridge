package top.luotiany1.mcqq.crossplay;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.plugin.Plugin;

/** Optional adapter for MCQQSpigot Storage. Owns neither the connection nor the worker. */
public final class GalPreferences {
    private final SpigotMasterGAL owner;
    GalPreferences(SpigotMasterGAL owner) { this.owner = owner; }

    static String key(UUID id, String setting) {
        if (!setting.matches("[a-z0-9_-]{1,40}:[a-z0-9_-]{1,40}"))
            throw new IllegalArgumentException("Expected namespace:setting");
        return "gal/" + id + "/" + setting;
    }

    public CompletableFuture<String> get(UUID id, String setting) {
        return call("get", key(id,setting));
    }

    public CompletableFuture<Void> put(UUID id, String setting, String value) {
        if (value != null && value.length() > 512) throw new IllegalArgumentException("Preference too long");
        return call("put", key(id,setting), value);
    }

    // Resolve at use time so standalone GAL and startup-phase consumers can coexist.
    @SuppressWarnings("unchecked")
    private <T> CompletableFuture<T> call(String operation, String... args) {
        try {
            if (!org.bukkit.Bukkit.isPrimaryThread()) throw new IllegalStateException("Server thread required");
            Plugin bridge = owner.getServer().getPluginManager().getPlugin("MCQQSpigot");
            if (bridge == null || !bridge.isEnabled()) throw new IllegalStateException("Storage offline");
            Object store = bridge.getClass().getMethod("storage").invoke(bridge);
            Class<?>[] types = args.length == 1 ? new Class[]{String.class} : new Class[]{String.class,String.class};
            return (CompletableFuture<T>)store.getClass().getMethod(operation,types).invoke(store,(Object[])args);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            CompletableFuture<T> result = new CompletableFuture<>();
            result.completeExceptionally(failure);
            return result;
        }
    }
}
