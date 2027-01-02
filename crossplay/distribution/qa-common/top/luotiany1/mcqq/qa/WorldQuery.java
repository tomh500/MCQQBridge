package top.luotiany1.mcqq.qa;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Read-only RPC against the explicitly selected existing development server. */
public final class WorldQuery {
    private WorldQuery() {}
    public static void arm(Object peer, Consumer<Runnable> execute, Runnable stop, String facade) throws Exception {
        Object api = Class.forName(facade).getMethod("api").invoke(null);
        AtomicBoolean done = new AtomicBoolean();
        Consumer<String> finish = result -> execute.accept(() -> {
            if (!done.compareAndSet(false, true)) return;
            System.out.println("CROSSPLAY_COMMUNICATION_QA " + result);
            try { Files.writeString(Path.of("communication-result.txt"), result); }
            catch (Exception failure) { failure.printStackTrace(); }
            stop.run();
        });
        Consumer<Object> ready = active -> {
            if (active != peer || done.get()) return;
            try {
                @SuppressWarnings("unchecked")
                CompletableFuture<byte[]> response = (CompletableFuture<byte[]>) api.getClass()
                        .getMethod("request", Object.class, String.class, byte[].class)
                        .invoke(api, peer, "mastergal:world", new byte[0]);
                response.whenComplete((bytes, failure) -> {
                    if (failure != null) finish.accept("FAIL: world RPC " + failure);
                    else if (bytes == null || bytes.length == 0 || bytes.length > 256)
                        finish.accept("FAIL: invalid world RPC response");
                    else finish.accept("PASS: Master handshake and world RPC; world="
                            + new String(bytes, StandardCharsets.UTF_8));
                });
            } catch (Exception failure) { finish.accept("FAIL: " + failure); }
        };
        api.getClass().getMethod("onReady", Consumer.class).invoke(api, ready);
        Thread timeout = new Thread(() -> {
            try { Thread.sleep(30000); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
            finish.accept("FAIL: Master handshake/RPC timeout");
        }, "crossplay-communication-timeout");
        timeout.setDaemon(true);
        timeout.start();
    }
}
