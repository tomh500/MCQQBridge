package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/** One client connection. Called on the client thread by the GAL event dispatcher. */
public final class GalCatalogPages {
    public static final int MAX_ITEMS = 128 * 16;
    public static final int MAX_RECIPES = 64 * 16;
    private final Map<String, Batch> pending = new HashMap<>();
    private final Map<String, Transfer> transfers = new HashMap<>();
    private static final String CHUNK = "mastergal:catalog_chunk_v1";
    public interface Consent {
        void ask(String namespace, int size, Consumer<Boolean> decision);
    }

    private static final class Transfer {
        final long started = System.nanoTime();
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        boolean accepted;
    }

    public boolean awaiting(String namespace) {
        Transfer t = transfers.get(namespace);
        return t != null && !t.accepted && System.nanoTime() - t.started < 120000000000L;
    }

    private static final class Batch {
        final JsonObject catalog;
        final int count;
        int next = 1;

        Batch(JsonObject first, int count) {
            this.catalog = first;
            this.count = count;
        }
    }

    public <P> void register(GalApi<P> api, Consumer<JsonObject> publish) {
        register(api, publish, (namespace, size, decision) -> decision.accept(false));
    }

    public <P> void register(GalApi<P> api, Consumer<JsonObject> publish, Consent consent) {
        api.onEvent("mastergal:catalog_offer_v1", (peer, bytes) -> {
            if (bytes.length < 9 || bytes.length > 40 || !api.canRequest(peer, CHUNK)) return;
            ByteBuffer header = ByteBuffer.wrap(bytes);
            int id = header.getInt(), size = header.getInt();
            String ns = new String(bytes, 8, bytes.length - 8, StandardCharsets.US_ASCII);
            if (size < 1 || !ns.matches("[a-z0-9_.-]{1,32}") || ns.equals("minecraft") || ns.equals("mastergal")) return;
            transfers.entrySet().removeIf(e -> !e.getValue().accepted && !awaiting(e.getKey()));
            if (transfers.size() >= 16 || transfers.containsKey(ns)) return;
            Transfer t = new Transfer();
            transfers.put(ns, t);
            Consumer<Boolean> decide = allow -> {
                if (transfers.get(ns) != t || t.accepted) return;
                if (!Boolean.TRUE.equals(allow) || !awaiting(ns)) {
                    transfers.remove(ns);
                    return;
                }
                t.accepted = true;
                fetch(api, peer, publish, ns, id, size, t);
            };
            if (size <= 1024 * 1024) decide.accept(true);
            else consent.ask(ns, size, decide);
        });
        api.onEvent("mastergal:content_catalog_v1", (client, bytes) -> receive(bytes, false, false, publish));
        api.onEvent("mastergal:content_catalog_gzip_v1", (client, bytes) -> receive(bytes, true, false, publish));
        api.onEvent("mastergal:content_pages_gzip_v1", (client, bytes) -> receive(bytes, true, true, publish));
    }

    public void clear() { pending.clear(); transfers.clear(); }

    private <P> void fetch(GalApi<P> api, P peer, Consumer<JsonObject> publish, String ns,
                           int id, int size, Transfer t) {
        int offset = t.bytes.size();
        byte[] request = ByteBuffer.allocate(8).putInt(id).putInt(offset).array();
        api.request(peer, CHUNK, request).whenComplete((chunk, failure) -> {
            if (transfers.get(ns) != t) return;
            if (failure != null || chunk == null || chunk.length != Math.min(8192, size - offset)) {
                transfers.remove(ns);
                return;
            }
            t.bytes.write(chunk, 0, chunk.length);
            if (t.bytes.size() < size) {
                fetch(api, peer, publish, ns, id, size, t);
                return;
            }
            transfers.remove(ns);
            JsonObject data = JsonParser.parseString(new String(t.bytes.toByteArray(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (!ns.equals(data.get("namespace").getAsString()) || number(data, "version") != 1
                    || data.getAsJsonArray("items").size() > MAX_ITEMS
                    || data.getAsJsonArray("recipes").size() > MAX_RECIPES) return;
            pending.remove(ns);
            publish.accept(data);
        });
    }

    void receive(byte[] bytes, boolean compressed, boolean paged, Consumer<JsonObject> publish) {
        String namespace = null;
        JsonObject ready;
        try {
            byte[] plain = compressed ? inflate(bytes) : bytes;
            if (plain.length > 65536) throw new IllegalArgumentException("Oversize catalog");
            JsonObject data = JsonParser.parseString(new String(plain, StandardCharsets.UTF_8)).getAsJsonObject();
            namespace = data.get("namespace").getAsString();
            if (!namespace.matches("[a-z0-9_.-]{1,32}") || namespace.equals("minecraft")
                    || namespace.equals("mastergal") || number(data, "version") != 1
                    || data.getAsJsonArray("items").size() > 128 || data.getAsJsonArray("recipes").size() > 64)
                throw new IllegalArgumentException("Invalid catalog frame");
            Batch prior = pending.remove(namespace);
            if (!paged) {
                ready = data;
            } else {
                int index = number(data, "page"), count = number(data, "pages");
                if (count < 1 || count > 16 || index < 0 || index >= count)
                    throw new IllegalArgumentException("Invalid catalog page");
                data.remove("page");
                data.remove("pages");
                if (index == 0) {
                    prior = new Batch(data, count);
                } else {
                    if (prior == null || prior.count != count || prior.next != index)
                        throw new IllegalArgumentException("Out-of-order catalog page");
                    prior.catalog.getAsJsonArray("items").addAll(data.getAsJsonArray("items"));
                    prior.catalog.getAsJsonArray("recipes").addAll(data.getAsJsonArray("recipes"));
                    prior.next++;
                }
                if (prior.next != count) {
                    if (pending.size() >= 16) throw new IllegalArgumentException("Too many pending catalogs");
                    pending.put(namespace, prior);
                    return;
                }
                ready = prior.catalog;
            }
        } catch (RuntimeException invalid) {
            if (namespace == null) clear();
            else pending.remove(namespace);
            throw new IllegalArgumentException("Rejected catalog frame", invalid);
        }
        publish.accept(ready);
    }

    private static int number(JsonObject obj, String key) {
        if (!obj.getAsJsonPrimitive(key).isNumber()) throw new IllegalArgumentException("Invalid " + key);
        return Integer.parseInt(obj.get(key).getAsString());
    }

    public static byte[] inflate(byte[] compressed) {
        if (compressed.length > 8192) throw new IllegalArgumentException("Catalog frame too large");
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            byte[] plain = in.readNBytes(65537);
            if (plain.length > 65536) throw new IllegalArgumentException("Catalog exceeds 64 KiB");
            return plain;
        } catch (IOException e) {
            throw new IllegalArgumentException("Corrupt compressed catalog", e);
        }
    }
}
