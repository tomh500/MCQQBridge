package top.luotiany1.mcqq.crossplay;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;

/** Register from the local entrypoint; handlers run on the Minecraft game thread. */
public final class VanillaMaster {
    public static final String VERSION = "0.4.3";
    private VanillaMaster() {}

    /** Opens the current Java display and its permission controls from a local entrypoint. */
    public static void openDisplay() {
        Minecraft.getInstance().execute(VanillaHooks::openDisplay);
    }
    public static void openModules() { Minecraft.getInstance().execute(VanillaHooks::openModules); }

    public static void listenForEvent(String action, Consumer<byte[]> handler) {
        VanillaHooks.requireRegistration();
        VanillaHooks.api().onEvent(action, (peer, bytes) -> handler.accept(bytes));
    }

    public static void onReady(Runnable handler) {
        VanillaHooks.requireRegistration();
        VanillaHooks.api().onReady(peer -> handler.run());
    }

    public static void listenForEvent(String namespace, String system, String event,
            Consumer<Map<String, Object>> handler) {
        VanillaHooks.requireRegistration();
        VanillaHooks.events().listenForEvent(namespace, system, event, (peer, data) -> handler.accept(data));
    }

    public static void listenForFunction(String namespace, String system, String function,
            Function<Map<String, Object>, Map<String, Object>> handler) {
        VanillaHooks.requireRegistration();
        VanillaHooks.events().listenForFunction(namespace, system, function, (peer, data) -> handler.apply(data));
    }

    public static CompletableFuture<Boolean> notifyToServer(String namespace, String system, String event,
            Map<String, Object> data) {
        Map<String, Object> snapshot = GalEventData.decode(GalEventData.encode(data));
        var result = new CompletableFuture<Boolean>();
        Minecraft.getInstance().execute(() -> {
            try { result.complete(VanillaHooks.events().notifyPeer(Minecraft.getInstance(), namespace, system, event, snapshot)); }
            catch (RuntimeException failure) { result.completeExceptionally(failure); }
        });
        return result;
    }

    public static CompletableFuture<Boolean> notifyToServer(String action, byte[] payload) {
        GalPacket.requirePayload(payload);
        byte[] snapshot = payload.clone();
        var result = new CompletableFuture<Boolean>();
        Minecraft.getInstance().execute(() -> {
            try { result.complete(VanillaHooks.api().sendEvent(Minecraft.getInstance(), action, snapshot)); }
            catch (RuntimeException failure) { result.completeExceptionally(failure); }
        });
        return result;
    }

    public static CompletableFuture<Map<String, Object>> callFunction(String namespace, String system,
            String function, Map<String, Object> data) {
        Map<String, Object> snapshot = GalEventData.decode(GalEventData.encode(data));
        var result = new CompletableFuture<Map<String, Object>>();
        Minecraft.getInstance().execute(() -> {
            try {
                VanillaHooks.events().callFunction(Minecraft.getInstance(), namespace, system, function, snapshot)
                        .whenComplete((reply, failure) -> {
                            if (failure != null) result.completeExceptionally(failure); else result.complete(reply);
                        });
            } catch (RuntimeException failure) { result.completeExceptionally(failure); }
        });
        return result;
    }
}
