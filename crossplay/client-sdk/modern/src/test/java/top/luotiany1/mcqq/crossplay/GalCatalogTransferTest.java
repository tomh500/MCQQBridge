package top.luotiany1.mcqq.crossplay;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** In-memory protocol test. Compile with common, spigot, client-sdk/modern and Gson. */
public final class GalCatalogTransferTest {
    private static final int LIMIT = 1024 * 1024;
    private static final String PEER = "player";
    private final ArrayDeque<Runnable> wire = new ArrayDeque<>();
    private final GalEndpoint<String> server = new GalEndpoint<>(false, this::toClient, e -> { throw e; });
    private final GalEndpoint<String> client = new GalEndpoint<>(true, this::toServer, e -> { throw e; });
    private final GalCatalogPages pages = new GalCatalogPages();
    private final List<Consumer<Boolean>> prompts = new ArrayList<>();
    private final List<String> published = new ArrayList<>();
    private final String catalog;
    private final int size;
    private int requests;
    private int received;
    private boolean allowed = true;

    private GalCatalogTransferTest(int size) {
        this.size = size;
        String header = "{'version':1,'namespace':'demo','items':[],'recipes':[],'padding':'";
        String tail = "'}";
        catalog = (header + "x".repeat(size - header.length() - tail.length()) + tail).replace('\'', '"');
        new GalContent<>(server).onReadyCatalog(catalog.getBytes(StandardCharsets.UTF_8), peer -> allowed);
        pages.register(client, json -> published.add(json.toString()), (ns, length, decision) -> {
            check("demo".equals(ns) && length == size, "incorrect consent details");
            prompts.add(decision);
        });
        connect();
    }

    private void toServer(String peer, byte[] bytes) {
        GalPacket frame = GalPacket.decode(bytes);
        if (frame.kind == GalPacket.Kind.REQUEST && GalContent.CHUNK.equals(frame.action)) {
            ByteBuffer query = ByteBuffer.wrap(frame.payload);
            check(query.getInt() == 0 && query.getInt() == received, "noncontiguous chunk request");
            requests++;
        }
        wire.add(() -> server.receive(peer, bytes));
    }

    private void toClient(String peer, byte[] bytes) {
        GalPacket frame = GalPacket.decode(bytes);
        wire.add(() -> {
            if (frame.kind == GalPacket.Kind.RESPONSE && GalContent.CHUNK.equals(frame.action)) {
                check(frame.payload.length == Math.min(GalPacket.MAX_PAYLOAD, size - received), "chunk size");
                received += frame.payload.length;
            }
            client.receive(peer, bytes);
        });
    }

    private void drain() {
        for (int i = 0; !wire.isEmpty(); i++) {
            check(i < 512, "unbounded message exchange");
            wire.remove().run();
        }
    }

    private void connect() {
        client.begin(PEER);
        drain();
        check(client.isReady(PEER) && server.isReady(PEER), "handshake");
    }

    private void disconnect() {
        client.close(PEER);
        pages.clear();
        server.close(PEER);
    }

    private void complete(int chunks) {
        drain();
        check(requests == chunks && received == size, "incomplete transfer");
        check(published.equals(List.of(catalog)), "expected one intact catalog");
    }

    private static void check(boolean ok, String failure) {
        if (!ok) throw new AssertionError(failure);
    }

    public static void main(String[] args) {
        GalCatalogTransferTest exact = new GalCatalogTransferTest(LIMIT);
        check(exact.prompts.isEmpty(), "1 MiB should not prompt");
        exact.complete(128);

        GalCatalogTransferTest over = new GalCatalogTransferTest(LIMIT + 1);
        check(over.requests == 0 && over.prompts.size() == 1 && over.pages.awaiting("demo"), "premature fetch");
        over.prompts.get(0).accept(true);
        over.prompts.get(0).accept(true);
        over.complete(129);

        GalCatalogTransferTest rejected = new GalCatalogTransferTest(LIMIT + 1);
        rejected.prompts.get(0).accept(false);
        rejected.prompts.get(0).accept(true);
        rejected.drain();
        check(rejected.requests == 0 && rejected.published.isEmpty() && !rejected.pages.awaiting("demo"), "rejected");

        GalCatalogTransferTest stale = new GalCatalogTransferTest(LIMIT + 1);
        stale.disconnect();
        stale.connect();
        stale.prompts.get(0).accept(true);
        stale.drain();
        check(stale.requests == 0 && stale.pages.awaiting("demo"), "old consent crossed sessions");
        stale.prompts.get(1).accept(true);
        stale.wire.remove().run(); // Server has queued a response, still in transit.
        stale.disconnect();
        stale.drain();
        check(stale.received == 8192 && stale.requests == 1 && stale.published.isEmpty(), "late response");

        GalCatalogTransferTest revoked = new GalCatalogTransferTest(LIMIT + 1);
        revoked.prompts.get(0).accept(true);
        revoked.wire.remove().run();
        revoked.allowed = false;
        revoked.drain();
        check(revoked.received == 8192 && revoked.requests == 2 && revoked.published.isEmpty(), "revoked permission");
        System.out.println("PASS catalog boundary, approval, refusal, reconnect, late response and permission revocation");
    }
}
