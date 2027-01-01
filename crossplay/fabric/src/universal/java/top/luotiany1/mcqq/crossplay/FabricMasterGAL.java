package top.luotiany1.mcqq.crossplay;

import java.util.Map;
import java.util.function.BiConsumer;

/** Binary compatibility for SDK adapters compiled before the FabricMaster rename. */
@Deprecated
public final class FabricMasterGAL {
    private FabricMasterGAL() {}

    public static <T> GalApi<T> api() {
        return FabricMaster.api();
    }

    public static <T> void listenForEvent(String namespace, String system, String event,
                                          BiConsumer<T, Map<String, Object>> handler) {
        FabricMaster.listenForEvent(namespace, system, event, handler);
    }

    public static boolean notifyToServer(String namespace, String system, String event, Map<String, Object> data) {
        return FabricMaster.notifyToServer(namespace, system, event, data);
    }
}
