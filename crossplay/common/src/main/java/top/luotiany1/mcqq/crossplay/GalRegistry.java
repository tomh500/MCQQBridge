package top.luotiany1.mcqq.crossplay;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Immutable, ordered bootstrap data. Never interprets class names, paths or commands. */
public final class GalRegistry {
    public static final int MAX_BYTES = 512 * 1024;
    public static final int MAX_ENTRIES = 4096;
    public static final String ACTION = "mastergal:registry_v1";
    public static final String COMPATIBILITY = "compatibility";
    private static final Pattern ID = Pattern.compile("[a-z0-9_]{1,64}:[a-z0-9_]{1,64}");
    public enum Kind { BLOCK, ITEM, ENTITY }

    public static final class Entry {
        private final Kind kind;
        private final String id;
        private final String carrier;

        public Entry(Kind kind, String id, String carrier) {
            if (kind == null || !ID.matcher(id).matches() || id.startsWith("minecraft:")
                    || !ID.matcher(carrier).matches() || !carrier.startsWith("minecraft:")) {
                throw new IllegalArgumentException("Invalid registry entry: " + id);
            }
            this.kind = kind;
            this.id = id;
            this.carrier = carrier;
        }

        public Kind kind() { return kind; }
        public String id() { return id; }
        public String carrier() { return carrier; }
    }

    private final List<Entry> entries;
    private final Map<String, Entry> byId;
    private final byte[] encoded;
    private final String digest;

    public GalRegistry(Iterable<Entry> source) {
        Map<String, Entry> sorted = new TreeMap<>();
        for (Entry e : source) {
            if (sorted.put(e.id(), e) != null) throw new IllegalArgumentException("Duplicate ID: " + e.id());
            if (sorted.size() > MAX_ENTRIES) throw new IllegalArgumentException("Too many registry entries");
        }
        byId = Collections.unmodifiableMap(sorted);
        entries = Collections.unmodifiableList(new ArrayList<>(sorted.values()));
        StringBuilder text = new StringBuilder();
        for (Entry e : entries) {
            text.append(e.kind()).append('\t').append(e.id()).append('\t').append(e.carrier()).append('\n');
        }
        encoded = text.toString().getBytes(StandardCharsets.US_ASCII);
        if (encoded.length > MAX_BYTES) throw new IllegalArgumentException("Registry too large");
        try {
            StringBuilder hex = new StringBuilder(64);
            for (byte value : MessageDigest.getInstance("SHA-256").digest(encoded)) {
                hex.append(Character.forDigit((value & 255) >>> 4, 16)).append(Character.forDigit(value & 15, 16));
            }
            digest = hex.toString();
        } catch (NoSuchAlgorithmException unavailable) {
            throw new AssertionError(unavailable);
        }
    }

    public List<Entry> entries() { return entries; }
    public Entry find(String id) { return byId.get(id); }
    public String digest() { return digest; }
    public byte[] encode() { return encoded.clone(); }

    /** A page request pins a snapshot so two generations can never be mixed. */
    byte[] page(byte[] request) {
        byte[] hash = digest.getBytes(StandardCharsets.US_ASCII);
        if (request.length == 0) return ByteBuffer.allocate(68).put(hash).putInt(encoded.length).array();
        if (request.length != 68) return null;
        for (int i = 0; i < hash.length; i++) if (request[i] != hash[i]) return null;
        int index = ByteBuffer.wrap(request).getInt(64);
        int size = GalPacket.MAX_PAYLOAD;
        if (index < 0 || index >= (encoded.length + size - 1) / size) return null;
        int start = index * size;
        return java.util.Arrays.copyOfRange(encoded, start, Math.min(start + size, encoded.length));
    }

    public static GalRegistry load(Path file) throws IOException {
        if (Files.notExists(file)) return new GalRegistry(Collections.<Entry>emptyList());
        try (InputStream in = Files.newInputStream(file)) {
            return read(in);
        }
    }

    public static GalRegistry read(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] page = new byte[8192];
        for (int n; (n = in.read(page)) != -1;) {
            if (buffer.size() + n > MAX_BYTES) throw new IOException("Registry too large");
            buffer.write(page, 0, n);
        }
        return parse(buffer.toByteArray());
    }

    public static GalRegistry parse(byte[] data) throws IOException {
        if (data.length > MAX_BYTES) throw new IOException("Registry too large");
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        List<Entry> entries = new ArrayList<>();
        int line = 0;
        try {
            for (String row : text.split("\\r?\\n")) {
                line++;
                if (row.isEmpty() || row.startsWith("#")) continue;
                String[] fields = row.split("\\t", -1);
                if (fields.length != 3 || entries.size() >= MAX_ENTRIES) {
                    throw new IOException("Invalid registry row or count at line " + line);
                }
                entries.add(new Entry(Kind.valueOf(fields[0]), fields[1], fields[2]));
            }
            return new GalRegistry(entries);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid registry at line " + line, invalid);
        }
    }
}
