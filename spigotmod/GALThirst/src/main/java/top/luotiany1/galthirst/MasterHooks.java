package top.luotiany1.galthirst;

import java.lang.reflect.Field;
import java.util.*;
import java.util.function.BiFunction;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import top.luotiany1.mcqq.crossplay.GalApi;

final class MasterHooks {
    private final GalApi<Player> api;
    private final Map<String, Object> installed = new HashMap<>();
    private final List<Object> callbacks;
    private final Set<Object> previous;
    private final List<Object> owned = new ArrayList<>();

    MasterHooks(GalApi<Player> api) {
        this.api = api;
        callbacks = field("ready");
        previous = Collections.newSetFromMap(new IdentityHashMap<>());
        previous.addAll(callbacks);
    }

    @SuppressWarnings("unchecked")
    private <T> T field(String name) {
        try {
            Field field = api.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return (T) field.get(api);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Unsupported Master callback registry", failure);
        }
    }

    void request(String action, BiFunction<Player, byte[], byte[]> handler) {
        Map<String, Object> requests = field("requests");
        Object old = requests.get(action);
        if (old != null) {
            // Releases before 0.1.16 left callbacks behind on disable.
            JavaPlugin owner = JavaPlugin.getProvidingPlugin(old.getClass());
            if (!owner.getName().equals("GALThirst") || owner.isEnabled())
                throw new IllegalStateException("Master action still owned by an enabled plugin: " + action);
            requests.put(action, handler);
        } else api.onRequest(action, handler);
        installed.put(action, handler);
    }

    void capture() {
        for (Object callback : callbacks) if (!previous.contains(callback)) owned.add(callback);
    }

    void close() {
        Map<String, Object> requests = field("requests");
        Map<String, Integer> local = field("local");
        installed.forEach((action, handler) -> {
            if (requests.remove(action, handler)) {
                int remaining = local.getOrDefault(action, 0) & ~2;
                if (remaining == 0) local.remove(action); else local.put(action, remaining);
            }
        });
        callbacks.removeAll(owned);
        installed.clear();
        owned.clear();
    }
}
