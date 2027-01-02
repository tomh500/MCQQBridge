package top.luotiany1.mcqq.crossplay;

import java.util.Map;
import java.util.function.BiConsumer;
import top.luotiany1.mcqq.launcher.PlatformBridge;

public final class FabricMaster {
    private static final String IMPL = "top.luotiany1.mcqq.platform.fabric.crossplay.FabricMaster";
    private FabricMaster() {}
    @SuppressWarnings("unchecked")
    public static <T> GalApi<T> api() {
        return (GalApi<T>) PlatformBridge.call(IMPL, "api", new Class<?>[0]);
    }
    public static <T> void listenForEvent(String namespace, String system, String event,
            BiConsumer<T, Map<String, Object>> handler) {
        new GalEventApi<T>(FabricMaster.<T>api()).listenForEvent(namespace, system, event, handler);
    }
    public static boolean notifyToServer(String namespace, String system, String event, Map<String, Object> data) {
        return (Boolean) PlatformBridge.call(IMPL, "notifyToServer",
                new Class<?>[] {String.class, String.class, String.class, Map.class}, namespace, system, event, data);
    }
}
