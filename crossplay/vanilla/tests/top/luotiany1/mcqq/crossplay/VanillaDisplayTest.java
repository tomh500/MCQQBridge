package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class VanillaDisplayTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        Queue<Runnable> wire = new ArrayDeque<>();
        @SuppressWarnings("unchecked") GalEndpoint<String>[] pair = new GalEndpoint[2];
        pair[0] = new GalEndpoint<>(true, (p, b) -> wire.add(() -> pair[1].receive(p, b)), e -> { throw e; });
        pair[1] = new GalEndpoint<>(false, (p, b) -> wire.add(() -> pair[0].receive(p, b)), e -> { throw e; });
        AtomicReference<JsonObject> panel = new AtomicReference<>();
        VanillaDisplay<String> display = new VanillaDisplay<>(pair[0], bytes -> panel.set(
                JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject()));
        var declarations = new LinkedHashMap<String, byte[]>();
        try (var in = VanillaDisplayTest.class.getResourceAsStream("OverlayDisplay.class")) {
            declarations.put("status", in.readAllBytes());
        }
        GalDisplayBatch batch = new GalDisplayBatch("demo", declarations);
        AtomicInteger accepts = new AtomicInteger(), buttons = new AtomicInteger();
        pair[1].onReady(p -> pair[1].sendEvent(p, GalDisplayBatch.OFFER, batch.offer().getBytes(StandardCharsets.US_ASCII)));
        pair[1].onRequest(GalDisplayBatch.FETCH, (p, b) -> batch.part(Integer.parseInt(new String(b, StandardCharsets.US_ASCII).substring(65))));
        pair[1].onEvent(GalDisplayBatch.ACCEPT, (p, b) -> {
            accepts.incrementAndGet();
            pair[1].sendEvent(p, GalProgram.STATE, (batch.programs.getFirst().digest + "|4").getBytes(StandardCharsets.US_ASCII));
        });
        pair[1].onEvent("galclient:overlay_result_v1", (p, b) -> buttons.incrementAndGet());
        var directory = Files.createTempDirectory("vanilla-display-");
        var decisions = directory.resolve("display.properties");
        try {
            display.begin("peer", "localhost:25565", decisions);
            pair[0].begin("peer");
            drain(wire);
            display.tick();
            String first = panel.get().get("id").getAsString();
            check(panel.get().get("title").getAsString().contains("整批"));
            check(display.reply(reply(first, "remember")));
            drain(wire);
            check(accepts.get() == 1 && Files.isRegularFile(decisions));
            display.tick();
            check(panel.get().toString().contains("progress") && panel.get().toString().contains("oxygen"));
            display.reply(reply(first, "reject"));
            check(accepts.get() == 1);
            display.raw("{\"id\":\"demo:button\",\"ttl_ms\":100,\"items\":[]}".getBytes(StandardCharsets.UTF_8));
            byte[] business = reply("demo:button", "ok");
            check(!display.reply(business));
            pair[0].sendEvent("peer", "galclient:overlay_result_v1", business);
            drain(wire);
            check(buttons.get() == 1);
            display.reset();
            check(display.reply(reply(first, "once")));
            pair[0].close("peer"); pair[1].close("peer");
            display.begin("peer", "localhost:25565", decisions);
            pair[0].begin("peer"); drain(wire);
            check(accepts.get() == 2);
            display.tick();
            check(display.reply(reply(panel.get().get("id").getAsString(), "manage")));
            display.tick();
            check(panel.get().get("title").getAsString().contains("管理"));
            check(display.reply(reply(panel.get().get("id").getAsString(), "revoke")));
            drain(wire);
            pair[0].close("peer"); pair[1].close("peer");
            display.begin("peer", "localhost:25565", decisions);
            pair[0].begin("peer"); drain(wire); display.tick();
            check(accepts.get() == 2 && panel.get().get("title").getAsString().contains("整批"));
            check(display.reply(reply(panel.get().get("id").getAsString(), "reject")));
            display.tick();
            check(accepts.get() == 2);
            System.out.println("PASS class declaration, consent/reject/revoke, remembered decision, C++ model, state event, business button, stale reply");
        } finally {
            Files.deleteIfExists(decisions);
            Files.deleteIfExists(directory);
        }
    }
    private static byte[] reply(String id, String control) {
        JsonObject result = new JsonObject();
        result.addProperty("id", id); result.addProperty("control", control);
        return result.toString().getBytes(StandardCharsets.UTF_8);
    }
    private static void drain(Queue<Runnable> wire) { while (!wire.isEmpty()) wire.remove().run(); }
}

final class OverlayDisplay {
    public static String display() { return "MAX 10\nLE 10 00FFFF oxygen"; }
}
