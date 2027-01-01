package top.luotiany1.mcqq.crossplay;

import java.util.*;

/** Ordered, immutable display declarations. Every class is inspected as data. */
public final class GalDisplayBatch {
    public static final String OFFER = "mastergal:display_batch_v1";
    public static final String FETCH = "mastergal:display_part_v1";
    public static final String ACCEPT = "mastergal:display_accept_v1";
    public static final int LIMIT = 32;
    public final String token;
    public final List<GalDisplayClass> classes;
    public final List<GalProgram> programs;
    private final List<byte[]> parts = new ArrayList<>();

    public GalDisplayBatch(String namespace, Map<String, byte[]> declarations) {
        if (!namespace.matches("[a-z0-9_]{1,32}") || declarations.isEmpty() || declarations.size() > LIMIT)
            throw new IllegalArgumentException("Invalid display batch");
        List<GalDisplayClass> parsed = new ArrayList<>();
        List<GalProgram> code = new ArrayList<>();
        Set<String> names = new HashSet<>();
        StringBuilder manifest = new StringBuilder("display-class-v1\n");
        int total = 0;
        for (Map.Entry<String, byte[]> entry : declarations.entrySet()) {
            byte[] bytes = entry.getValue().clone();
            GalDisplayClass cls = new GalDisplayClass(bytes);
            if (!names.add(cls.name)) throw new IllegalArgumentException("Duplicate display class");
            GalProgram program = new GalProgram(namespace + ":" + entry.getKey(), cls.source);
            manifest.append(program.id).append('|').append(Base64.getEncoder().encodeToString(bytes)).append('\n');
            parsed.add(cls);
            code.add(program);
            total += bytes.length;
            parts.add(bytes);
        }
        token = namespace + "|" + parts.size() + "|" + total + "|" + GalProgram.hash(manifest.toString());
        classes = Collections.unmodifiableList(parsed);
        programs = Collections.unmodifiableList(code);
    }

    public byte[] part(int index) { return parts.get(index).clone(); }
    public String offer() {
        StringBuilder out = new StringBuilder(token);
        for (GalProgram program : programs) out.append('|').append(program.id.substring(program.id.indexOf(':') + 1));
        return out.toString();
    }
}
