import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

/** Isolate platform implementations while preserving the shared public API identity. */
public final class RelocateJar {
    private static final Set<String> API = Set.of(
            "top/luotiany1/mcqq/crossplay/GalApi", "top/luotiany1/mcqq/crossplay/GalEventApi");
    private static final class Names extends Remapper {
        final Map<String, String> prefixes;
        Names(Map<String, String> prefixes) { this.prefixes = prefixes; }
        boolean shared(String name) {
            return API.stream().anyMatch(api -> name.equals(api) || name.startsWith(api + "$"));
        }
        @Override public String map(String name) {
            if (shared(name)) return name;
            for (var pair : prefixes.entrySet())
                if (name.startsWith(pair.getKey())) return pair.getValue() + name.substring(pair.getKey().length());
            return name;
        }
        String text(String value) {
            // JSON metadata and reflection literals use dotted names; paths use slash names.
            for (var pair : prefixes.entrySet()) {
                value = value.replace(pair.getKey(), pair.getValue())
                        .replace(pair.getKey().replace('/', '.'), pair.getValue().replace('/', '.'));
            }
            for (String api : API) for (var pair : prefixes.entrySet()) {
                if (api.startsWith(pair.getKey())) {
                    String moved = pair.getValue() + api.substring(pair.getKey().length());
                    value = value.replace(moved, api).replace(moved.replace('/', '.'), api.replace('/', '.'));
                }
            }
            return value;
        }
        @Override public Object mapValue(Object value) {
            return value instanceof String s ? text(s) : super.mapValue(value);
        }
    }
    private static byte[] relocate(byte[] input, Names names) throws IOException {
        var output = new ByteArrayOutputStream();
        var seen = new HashSet<String>();
        try (var source = new ZipInputStream(new ByteArrayInputStream(input));
             var target = new ZipOutputStream(output)) {
            for (ZipEntry entry; (entry = source.getNextEntry()) != null;) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                byte[] data = source.readAllBytes();
                if (name.endsWith(".class")) {
                    var reader = new ClassReader(data);
                    if (names.shared(reader.getClassName())) continue;
                    var writer = new ClassWriter(0);
                    reader.accept(new ClassRemapper(writer, names), 0);
                    name = names.map(reader.getClassName()) + ".class";
                    data = writer.toByteArray();
                    // Verify the transformed constant pool without rewriting its class version.
                    new ClassReader(data);
                } else if (name.endsWith(".jar")) {
                    data = relocate(data, names);
                } else if (name.endsWith(".json") || name.endsWith(".toml") || name.endsWith(".properties")
                        || name.equals("META-INF/MANIFEST.MF") || name.startsWith("META-INF/services/")) {
                    data = names.text(new String(data, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
                }
                if (!seen.add(name)) throw new IOException("Relocation collision: " + name);
                var copy = new ZipEntry(name); copy.setTime(0);
                target.putNextEntry(copy); target.write(data); target.closeEntry();
            }
        }
        return output.toByteArray();
    }
    public static void main(String[] args) throws Exception {
        var mappings = new LinkedHashMap<String, String>();
        for (int i = 2; i < args.length; i++) {
            String[] pair = args[i].split("=", 2);
            mappings.put(pair[0], pair[1]);
        }
        Files.write(Path.of(args[1]), relocate(Files.readAllBytes(Path.of(args[0])), new Names(mappings)));
    }
}
