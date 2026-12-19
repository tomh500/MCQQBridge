package top.luotiany1.mcqq.crossplay;

import java.util.Objects;
import java.util.function.Supplier;

/** Optional client operations. Only use on the game thread, after the ready callback. */
public final class GalContent<P> {
    public static final String CATALOG = "mastergal:content_catalog_v1";
    public static final String COMPRESSED = "mastergal:content_catalog_gzip_v1";
    public static final String PAGES = "mastergal:content_pages_gzip_v1";
    public static final String OFFER = "mastergal:catalog_offer_v1";
    public static final String CHUNK = "mastergal:catalog_chunk_v1";
    private final java.util.List<java.util.function.BiFunction<P, Integer, byte[]>> sources = new java.util.ArrayList<>();
    public static final String STATUS = "mastergal:status_row_v1";
    private final GalApi<P> api;

    GalContent(GalApi<P> api) {
        this.api = Objects.requireNonNull(api);
        api.onRequest(CHUNK, (peer, query) -> {
            if (query.length != 8) return null;
            java.nio.ByteBuffer input = java.nio.ByteBuffer.wrap(query);
            int id = input.getInt();
            if (id < 0 || id >= sources.size() || !api.canSendEvent(peer, OFFER)) return null;
            return sources.get(id).apply(peer, input.getInt());
        });
    }

    /** Cache a snapshot once. Content registration never changes server recipes. */
    public void onReadyCatalog(byte[] snapshot, java.util.function.Predicate<P> allowed) {
        onReadyCatalog(snapshot, null, allowed);
    }

    /** Large catalogs use an independently negotiated frame. Older clients can receive a small subset. */
    public void onReadyCatalog(byte[] snapshot, byte[] subset, java.util.function.Predicate<P> allowed) {
        onReadyPages(java.util.Collections.emptyList(), snapshot, subset, allowed);
    }

    /** Each independent gzip frame contains a zero-based page and a total pages count. */
    public void onReadyPages(java.util.List<byte[]> pages, byte[] snapshot, byte[] subset,
                             java.util.function.Predicate<P> allowed) {
        Objects.requireNonNull(allowed);
        if (pages.size() > 16) throw new IllegalArgumentException("Too many catalog pages");
        java.util.List<byte[]> frames = new java.util.ArrayList<>();
        for (byte[] page : pages) {
            if (page.length > 65536) throw new IllegalArgumentException("Catalog page exceeds 64 KiB");
            byte[] frame = compress(page);
            GalPacket.requirePayload(frame);
            frames.add(frame);
        }
        boolean large = snapshot.length > GalPacket.MAX_PAYLOAD;
        final byte[] frozen = snapshot.length > 65536 ? null : large ? compress(snapshot) : snapshot.clone();
        final byte[] legacy = subset == null ? null : subset.clone();
        if (legacy != null) GalPacket.requirePayload(legacy);
        if (frozen == null || frozen.length > GalPacket.MAX_PAYLOAD) {
            byte[] data = snapshot.clone();
            String namespace = new com.google.gson.JsonParser().parse(
                    new String(data, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject().get("namespace").getAsString();
            if (!namespace.matches("[a-z0-9_.-]{1,32}") || namespace.equals("minecraft") || namespace.equals("mastergal"))
                throw new IllegalArgumentException("Invalid catalog namespace");
            byte[] offer = java.nio.ByteBuffer.allocate(8 + namespace.length()).putInt(sources.size()).putInt(data.length)
                    .put(namespace.getBytes(java.nio.charset.StandardCharsets.US_ASCII)).array();
            sources.add((peer, offset) -> {
                if (offset < 0 || offset >= data.length || offset % GalPacket.MAX_PAYLOAD != 0 || !allowed.test(peer)) return null;
                int length = Math.min(data.length - offset, GalPacket.MAX_PAYLOAD);
                return java.util.Arrays.copyOfRange(data, offset, offset + length);
            });
            api.onReady(peer -> {
                if (!allowed.test(peer) || api.sendEvent(peer, OFFER, offer)) return;
                if (!frames.isEmpty() && api.canSendEvent(peer, PAGES)) {
                    for (byte[] frame : frames) if (!api.sendEvent(peer, PAGES, frame)) break;
                } else if (legacy != null) api.sendEvent(peer, CATALOG, legacy);
            });
            return;
        }
        api.onReady(peer -> {
            if (!allowed.test(peer)) return;
            if (!frames.isEmpty() && api.canSendEvent(peer, PAGES)) {
                for (byte[] frame : frames) if (!api.sendEvent(peer, PAGES, frame)) break;
                return;
            }
            if (!large) api.sendEvent(peer, CATALOG, frozen);
            else if (!api.sendEvent(peer, COMPRESSED, frozen) && legacy != null) {
                api.sendEvent(peer, CATALOG, legacy);
            }
        });
    }

    private static byte[] compress(byte[] snapshot) {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream gzip = new java.util.zip.GZIPOutputStream(output)) {
            gzip.write(snapshot);
        } catch (java.io.IOException unexpected) {
            throw new IllegalStateException(unexpected);
        }
        return output.toByteArray();
    }

    /** One generic two-points-per-icon HUD. All identifiers come from the plugin resource pack. */
    public boolean row(P peer, String id, int slots, int value, int reserve, java.util.Map<String,String> sprites) {
        if (!supportsStatus(peer)) return false;
        if (!GalPacket.validAction(id) || slots < 1 || slots > 10 || value < 0 || value > 2 * slots
                || reserve < 0 || reserve > 2 * slots) throw new IllegalArgumentException("Invalid status row");
        String prefix = id.substring(0, id.indexOf(':') + 1);
        StringBuilder json = new StringBuilder("{\"id\":\"").append(id)
                .append("\",\"visible\":true,\"slots\":").append(slots)
                .append(",\"value\":").append(value).append(",\"reserve\":").append(reserve)
                .append(",\"sprites\":{");
        for (String key : new String[]{"full", "half", "empty", "marker"}) {
            String sprite = sprites.get(key);
            if (sprite == null && key.equals("marker")) continue;
            if (!GalPacket.validAction(sprite) || !sprite.startsWith(prefix) || sprite.contains(".."))
                throw new IllegalArgumentException("Invalid sprite " + key);
            if (!key.equals("full")) json.append(',');
            json.append('"').append(key).append("\":\"").append(sprite).append('"');
        }
        return api.sendEvent(peer, STATUS, json.append("}}").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public boolean hide(P peer, String id) {
        if (!GalPacket.validAction(id)) throw new IllegalArgumentException("Invalid row id");
        return status(peer, () -> ("{\"id\":\"" + id + "\",\"visible\":false}")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** False means the plugin should use its native fallback. */
    public boolean status(P peer, Supplier<byte[]> row) {
        return api.canSendEvent(peer, STATUS) && api.sendEvent(peer, STATUS, row.get());
    }

    public boolean supportsStatus(P peer) {
        return api.canSendEvent(peer, STATUS);
    }
}
