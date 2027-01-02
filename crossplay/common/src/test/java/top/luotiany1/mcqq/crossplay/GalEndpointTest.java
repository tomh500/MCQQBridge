package top.luotiany1.mcqq.crossplay;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public final class GalEndpointTest {
    private static final String PEER = "player";
    private static final String CLIENT_ACTION = "test:client";
    private static final String SERVER_ACTION = "test:server";
    private static final byte[] DATA = "验证".getBytes(StandardCharsets.UTF_8);

    private static void check(boolean condition) {
        if (!condition) {
            throw new AssertionError("MasterGAL test condition failed");
        }
    }

    public static void main(String[] args) {
        GalEndpoint<String> scoped = new GalEndpoint<>(false, (peer, bytes) -> {}, error -> { throw error; });
        java.util.function.BiFunction<String, byte[], byte[]> owned = (peer, bytes) -> bytes;
        scoped.onRequest("test:reload", owned);
        scoped.onEvent("test:reload", (peer, bytes) -> {});
        check(!scoped.removeRequest("test:reload", (peer, bytes) -> bytes));
        check(scoped.removeRequest("test:reload", owned));
        check(!scoped.removeRequest("test:reload", owned));
        scoped.onRequest("test:reload", owned);
        check(scoped.removeRequest("test:reload", owned));

        AtomicReference<GalEndpoint<String>> client = new AtomicReference<>();
        AtomicBoolean drop = new AtomicBoolean();
        GalEndpoint<String> server = new GalEndpoint<>(false,
                (peer, data) -> client.get().receive(peer, data),
                failure -> { throw failure; });
        client.set(new GalEndpoint<>(true, (peer, data) -> {
            if (!drop.get()) {
                server.receive(peer, data);
            }
        }, failure -> { throw failure; }));
        AtomicBoolean clientEvent = new AtomicBoolean();
        AtomicBoolean serverEvent = new AtomicBoolean();
        server.onRequest(SERVER_ACTION, (peer, data) -> data);
        client.get().onRequest(CLIENT_ACTION, (peer, data) -> data);
        client.get().onRequest("test:rejected", (peer, data) -> null);
        client.get().onEvent(CLIENT_ACTION, (peer, data) -> clientEvent.set(Arrays.equals(DATA, data)));
        server.onEvent(SERVER_ACTION, (peer, data) -> serverEvent.set(Arrays.equals(DATA, data)));

        GalEventApi<String> clientEvents = new GalEventApi<>(client.get());
        GalEventApi<String> serverEvents = new GalEventApi<>(server);
        AtomicReference<Map<String, Object>> reply = new AtomicReference<>();
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("value", Arrays.asList(true, null, "测试", Long.MAX_VALUE,
                new BigInteger("18446744073709551615"), Collections.singletonMap("page", 2)));
        clientEvents.listenForEvent("test", "Server", "Update", (peer, data) -> reply.set(data));
        serverEvents.listenForEvent("test", "Client", "Select", (peer, data) ->
                check(serverEvents.notifyPeer(peer, "test", "Server", "Update", data)));
        check(!clientEvents.notifyPeer(PEER, "test", "Client", "Select", event));
        check(!server.canRequest(PEER, CLIENT_ACTION));
        serverEvents.listenForFunction("test", "Client", "Describe", (peer, data) -> data);
        client.get().begin(PEER);
        check(event.equals(clientEvents.callFunction(PEER, "test", "Client", "Describe", event).join()));
        check(Arrays.equals(server.request(PEER, GalRegistry.ACTION, new byte[0]).join(),
                GalRegistry.COMPATIBILITY.getBytes(StandardCharsets.US_ASCII)));
        check(server.request(PEER, GalRegistry.ACTION, DATA).isCompletedExceptionally());
        check(server.canRequest(PEER, CLIENT_ACTION) && client.get().canRequest(PEER, SERVER_ACTION));
        check(clientEvents.notifyPeer(PEER, "test", "Client", "Select", event));
        check(event.equals(reply.get()));
        check(!clientEvents.notifyPeer(PEER, "test", "client", "Select", event));
        check(!clientEvents.notifyPeer(PEER, "test", "-client", "Select", event));
        checkRejected(() -> GalEventData.decode(new byte[] {1, 0, 1, 0, 1, 65, 99}));
        checkRejected(() -> GalEventData.decode(new byte[] {1, 0, 0, 1}));
        checkRejected(() -> GalEventData.encode(Collections.singletonMap("value", new Object())));
        checkRejected(() -> GalEventData.encode(Collections.singletonMap("value", new String(new char[8192]))));
        Map<String, Object> cycle = new LinkedHashMap<>();
        cycle.put("cycle", cycle);
        checkRejected(() -> GalEventData.encode(cycle));
        check(client.get().sendEvent(PEER, SERVER_ACTION, DATA) && serverEvent.get());
        check(server.sendEvent(PEER, CLIENT_ACTION, DATA) && clientEvent.get());
        check(Arrays.equals(server.request(PEER, CLIENT_ACTION, DATA).join(), DATA));
        check(Arrays.equals(client.get().request(PEER, SERVER_ACTION, DATA).join(), DATA));
        check(server.request(PEER, "test:rejected", DATA).isCompletedExceptionally());
        check(!server.sendEvent(PEER, "test:unknown", DATA));

        drop.set(true);
        CompletableFuture<byte[]> pending = client.get().request(PEER, SERVER_ACTION, DATA);
        check(!pending.isDone());
        client.get().receive(PEER, GalPacket.reset());
        check(pending.isCompletedExceptionally() && !client.get().canRequest(PEER, SERVER_ACTION));
        check(!clientEvents.notifyPeer(PEER, "test", "Client", "Select", event));
        drop.set(false);
        server.close(PEER);
        client.get().begin(PEER);
        check(client.get().canRequest(PEER, SERVER_ACTION));
        check(GalPacket.decode(new byte[GalPacket.MAX_FRAME + 1]) == null);
        check(GalPacket.decode(new byte[] {1, 4, 0, 0, 0, 0, 1, 65}) == null);
        System.out.println("GAL capability exchange, structured and raw events, requests, and session reset passed");
    }

    private static void checkRejected(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Invalid structured event was accepted");
    }
}
