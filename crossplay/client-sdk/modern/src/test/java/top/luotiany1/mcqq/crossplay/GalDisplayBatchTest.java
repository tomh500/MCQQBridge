package top.luotiany1.mcqq.crossplay;

import java.nio.file.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

public final class GalDisplayBatchTest {
    private static final String P = "peer";
    private final Queue<Runnable> wire = new ArrayDeque<>();
    private final GalEndpoint<String> server = new GalEndpoint<>(false, this::toClient, e -> { throw e; });
    private final GalEndpoint<String> client = new GalEndpoint<>(true, this::toServer, e -> { throw e; });
    private final GalTrust<String> trust = new GalTrust<>(client);
    private GalDisplayBatch batch;
    private int accepts;
    private boolean corrupt;

    private void toClient(String p, byte[] b) { wire.add(() -> client.receive(p, b)); }
    private void toServer(String p, byte[] b) { wire.add(() -> server.receive(p, b)); }
    private void drain() { while (!wire.isEmpty()) wire.remove().run(); }
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    private void connect(Path file, String address) {
        client.close(P);
        server.close(P);
        trust.begin(P, address, file);
        client.begin(P);
        drain();
    }
    private void run(Path file) throws Exception {
        var map = new LinkedHashMap<String, byte[]>();
        for (String name : List.of("First", "Second")) {
            try (var in = getClass().getResourceAsStream(name + "Hud.class")) {
                map.put(name.toLowerCase(Locale.ROOT), in.readAllBytes());
            }
        }
        batch = new GalDisplayBatch("demo", map);
        server.onReady(p -> server.sendEvent(p, GalDisplayBatch.OFFER, batch.offer().getBytes(US_ASCII)));
        server.onRequest(GalDisplayBatch.FETCH, (p, b) -> {
            int index = Integer.parseInt(new String(b, US_ASCII).substring(65));
            return batch.part(corrupt ? 0 : index);
        });
        server.onEvent(GalDisplayBatch.ACCEPT, (p, b) -> {
            check(batch.token.equals(new String(b, US_ASCII)));
            accepts++;
        });
        connect(file, "a");
        String token = trust.batchOffer();
        check(batch.token.equals(token) && accepts == 0 && trust.batchClasses(token).size() == 2);
        check(trust.batchListing(token, 1).contains("areturn"));
        check(trust.decideBatch(token, false, false) && trust.batchOffer() == null);
        connect(file, "a");
        check(trust.decideBatch(token, true, false) && !trust.decideBatch(token, true, false));
        drain();
        check(accepts == 1);
        for (GalProgram program : batch.programs)
            server.sendEvent(P, GalProgram.STATE, (program.digest + "|1").getBytes(US_ASCII));
        drain();
        var labels = new ArrayList<String>();
        trust.draw((label, rgb, value, max) -> labels.add(label));
        check(labels.equals(List.of("first", "second")));
        connect(file, "a");
        check(trust.decideBatch(token, true, true));
        drain();
        connect(file, "a");
        check(accepts == 3 && trust.batchOffer() == null);
        connect(file, "b");
        check(token.equals(trust.batchOffer()));
        corrupt = true;
        connect(file, "a");
        check(accepts == 3 && !trust.hasOffers());
        corrupt = false;
        map.put("first", map.remove("first"));
        batch = new GalDisplayBatch("demo", map);
        connect(file, "a");
        check(batch.token.equals(trust.batchOffer()) && !trust.decideBatch(token, true, true));
        map.put("second", map.remove("second"));
        batch = new GalDisplayBatch("demo", map);
        connect(file, "a");
        check(accepts == 4 && trust.revoke());
        drain();
        connect(file, "a");
        check(token.equals(trust.batchOffer()));
    }
    public static void main(String[] args) throws Exception {
        Path file = Files.createTempFile("display", ".properties");
        try { new GalDisplayBatchTest().run(file); }
        finally { Files.deleteIfExists(file); }
    }
}

final class FirstHud {
    public static String display() { return "MAX 10\nLE 10 00FFFF first"; }
}
final class SecondHud {
    public static String display() { return "MAX 10\nLE 10 00FFFF second"; }
}
