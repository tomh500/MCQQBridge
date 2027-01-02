package top.luotiany1.mcqq.crossplay;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;
import net.minecraft.client.Minecraft;

/** Same local-entrypoint API as the modern Java adapter, compiled for Java 8. */
public final class VanillaMaster {
    public static final String VERSION = "0.4.3";
    private VanillaMaster() {}
    public static void openDisplay() { Minecraft.getMinecraft().addScheduledTask(LegacyHooks::openDisplay); }
    public static void openModules() { Minecraft.getMinecraft().addScheduledTask(LegacyHooks::openModules); }
    public static void listenForEvent(String action, Consumer<byte[]> handler) {
        LegacyHooks.requireRegistration(); LegacyHooks.api().onEvent(action, (peer, bytes) -> handler.accept(bytes));
    }
    public static void onReady(Runnable handler) { LegacyHooks.requireRegistration(); LegacyHooks.api().onReady(peer -> handler.run()); }
    public static void listenForEvent(String namespace, String system, String event, Consumer<Map<String, Object>> handler) {
        LegacyHooks.requireRegistration(); LegacyHooks.events().listenForEvent(namespace, system, event, (peer, data) -> handler.accept(data));
    }
    public static void listenForFunction(String namespace, String system, String function, Function<Map<String, Object>, Map<String, Object>> handler) {
        LegacyHooks.requireRegistration(); LegacyHooks.events().listenForFunction(namespace, system, function, (peer, data) -> handler.apply(data));
    }
    public static CompletableFuture<Boolean> notifyToServer(String action, byte[] payload) {
        GalPacket.requirePayload(payload); final byte[] snapshot = payload.clone();
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        Minecraft.getMinecraft().addScheduledTask(() -> {
            try { result.complete(LegacyHooks.api().sendEvent(Minecraft.getMinecraft(), action, snapshot)); }
            catch (RuntimeException failure) { result.completeExceptionally(failure); }
        }); return result;
    }
    public static CompletableFuture<Boolean> notifyToServer(String namespace, String system, String event, Map<String, Object> data) {
        final Map<String, Object> snapshot = GalEventData.decode(GalEventData.encode(data));
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        Minecraft.getMinecraft().addScheduledTask(() -> {
            try { result.complete(LegacyHooks.events().notifyPeer(Minecraft.getMinecraft(), namespace, system, event, snapshot)); }
            catch (RuntimeException failure) { result.completeExceptionally(failure); }
        }); return result;
    }
    public static CompletableFuture<Map<String, Object>> callFunction(String namespace, String system, String function, Map<String, Object> data) {
        final Map<String, Object> snapshot = GalEventData.decode(GalEventData.encode(data));
        CompletableFuture<Map<String, Object>> result = new CompletableFuture<>();
        Minecraft.getMinecraft().addScheduledTask(() -> {
            try { LegacyHooks.events().callFunction(Minecraft.getMinecraft(), namespace, system, function, snapshot)
                    .whenComplete((reply, failure) -> { if (failure != null) result.completeExceptionally(failure); else result.complete(reply); }); }
            catch (RuntimeException failure) { result.completeExceptionally(failure); }
        }); return result;
    }
}
