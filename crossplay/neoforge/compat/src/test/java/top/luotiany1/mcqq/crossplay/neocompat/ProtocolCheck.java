package top.luotiany1.mcqq.crossplay.neocompat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import top.luotiany1.mcqq.crossplay.GalApi;
import top.luotiany1.mcqq.crossplay.GalEventApi;

public final class ProtocolCheck {
    private static final Object PEER = new Object();
    private static final ArrayDeque<byte[]> toServer = new ArrayDeque<>(), toClient = new ArrayDeque<>();
    private static final List<String> notices = new ArrayList<>();
    private static final GalEndpoint<Object> client = new GalEndpoint<>(true, (p, b) -> toServer.add(b), e -> { throw e; });
    private static final GalEndpoint<Object> server = new GalEndpoint<>(false, (p, b) -> toClient.add(b), e -> { throw e; });
    private static final byte[] EMPTY = new byte[0];
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); }
    private static void pump() {
        for (int i = 0; i < 100 && (!toServer.isEmpty() || !toClient.isEmpty()); i++) {
            while (!toServer.isEmpty()) server.receive(PEER, toServer.remove());
            while (!toClient.isEmpty()) client.receive(PEER, toClient.remove());
        }
        check(toServer.isEmpty() && toClient.isEmpty(), "protocol pump did not settle");
    }
    private static String ask(String action, byte[] query) {
        CompletableFuture<byte[]> response = server.request(PEER, action, query);
        pump();
        return new String(response.join(), StandardCharsets.UTF_8);
    }
    public static void main(String[] args) {
        BasicProfile.install(client, () -> "1.21.11", () -> "21.11.49", (p, text) -> notices.add(text));
        server.onRequest("mastergal:world", (p, b) -> "lobby".getBytes(StandardCharsets.UTF_8));
        List<byte[]> events = new ArrayList<>();
        server.onEvent("mastergal:client_event", (p, b) -> events.add(b));
        GalApi<Object> publicIdentity = client;
        GalEventApi<Object> clientEvents = new GalEventApi<>(publicIdentity);
        GalEventApi<Object> serverEvents = new GalEventApi<>(server);
        clientEvents.listenForFunction("demo", "network", "Echo", (p, data) -> data);
        List<Map<String, Object>> structured = new ArrayList<>();
        serverEvents.listenForEvent("demo", "network", "Message", (p, data) -> structured.add(data));
        client.begin(PEER); pump();
        check(client.isReady(PEER) && server.isReady(PEER), "HELLO/WELCOME");
        check(ask("mastergal:client_info", EMPTY).equals("1.21.11"), "client info");
        check(ask("mastergal:sdk_profile_v1", EMPTY).equals("neoforge|1.21.11|21.11.49|compatibility"), "compatibility profile");
        check(ask("mastergal:registry_v1", EMPTY).equals("compatibility"), "registry compatibility response");
        check(!server.canRequest(PEER, "mastergal:menu_render_version") &&
                !server.canRequest(PEER, "mastergal:content_v1"), "no rendering/content advertisement");
        CompletableFuture<byte[]> rejected = server.request(PEER, "mastergal:sdk_profile_v1", new byte[]{1});
        pump(); check(rejected.isCompletedExceptionally(), "invalid profile input rejected");
        check(server.sendEvent(PEER, "mastergal:notice", "hello".getBytes(StandardCharsets.UTF_8)), "notice send");
        pump(); check(notices.equals(List.of("MasterGAL: hello")), "notice receive");
        check(client.sendEvent(PEER, "mastergal:client_event", new byte[]{7}), "event send");
        pump(); check(events.size() == 1 && Arrays.equals(events.get(0), new byte[]{7}), "event receive");
        CompletableFuture<byte[]> world = client.request(PEER, "mastergal:world", EMPTY);
        pump(); check(new String(world.join(), StandardCharsets.UTF_8).equals("lobby"), "client RPC");
        CompletableFuture<Map<String, Object>> echo = serverEvents.callFunction(PEER, "demo", "network", "Echo", Map.of("text", "hello"));
        pump(); check(echo.join().equals(Map.of("text", "hello")), "original public structured RPC identity");
        check(clientEvents.notifyPeer(PEER, "demo", "network", "Message", Map.of("text", "event")), "structured event send");
        pump(); check(structured.equals(List.of(Map.of("text", "event"))), "structured event receive");
        CompletableFuture<byte[]> pending = client.request(PEER, "mastergal:world", EMPTY);
        toServer.clear(); client.receive(PEER, GalPacket.reset());
        check(!client.isReady(PEER) && pending.isCompletedExceptionally(), "RESET closes pending RPC");
        client.begin(PEER); pump(); check(client.isReady(PEER), "handshake after backend reset");
        client.close(PEER); server.close(PEER);
        check(!client.isReady(PEER) && !server.isReady(PEER), "disconnect close");
        check(GalPacket.decode(new byte[0]) == null && GalPacket.decode(new byte[GalPacket.MAX_FRAME + 1]) == null,
                "malformed and oversized GAL frames rejected");
        System.out.println("PASS NeoForge basic: handshake, original API identity, compatibility profile, events, RPC, reset, malformed frames");
    }
}
