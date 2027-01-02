import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

/** Build-time only: reobfuscates our classes and privately relocates ASM. No game class is emitted. */
public final class LegacyRemap {
    public static void main(String[] args) throws Exception {
        final Map<String, String> classes = new HashMap<>(), obfNames = new HashMap<>();
        final Map<String, String> srgMembers = new HashMap<>(), members = new HashMap<>();
        List<String> obf = Files.readAllLines(Paths.get(args[1]));
        List<String> mcp = Files.readAllLines(Paths.get(args[2]));
        for (String line : obf) if (!line.startsWith("\t") && !line.trim().isEmpty()) {
            String[] f = line.split(" "); classes.put(f[1], f[0]); obfNames.put(f[0], f[1]);
        }
        Remapper named = new Remapper() { @Override public String map(String value) { return obfNames.containsKey(value) ? obfNames.get(value) : value; } };
        String owner = "";
        for (String line : obf) {
            String[] f = line.trim().split(" ");
            if (!line.startsWith("\t")) { owner = f[1]; continue; }
            if (f.length == 2) srgMembers.put(owner + "." + f[1], f[0]);
            else srgMembers.put(owner + "." + f[2] + named.mapMethodDesc(f[1]), f[0]);
        }
        for (String line : mcp) {
            String[] f = line.trim().split(" ");
            if (!line.startsWith("\t")) { owner = f[0]; continue; }
            String target = srgMembers.get(owner + "." + f[f.length - 1] + (f.length == 3 ? f[1] : ""));
            if (target != null) members.put(owner + "." + f[0] + (f.length == 3 ? f[1] : ""), target);
        }
        final JarFile game = new JarFile(args[0]);
        final Path input = Paths.get(args[3]);
        final Map<String, String[]> parents = new HashMap<>();
        Remapper remapper = new Remapper() {
            @Override public String map(String name) {
                if (name.startsWith("org/objectweb/asm/")) return "top/luotiany1/mcqq/vanilla/internal/asm/" + name.substring("org/objectweb/asm/".length());
                return classes.containsKey(name) ? classes.get(name) : name;
            }
            String member(String type, String name, String desc, Set<String> seen) {
                if (type == null || !seen.add(type)) return null;
                String value = members.get(type + "." + name + desc);
                if (value != null) return value;
                String[] inherited = parents.get(type);
                if (inherited == null) {
                    try {
                        Path local = input.resolve(type + ".class");
                        InputStream stream = Files.isRegularFile(local) ? Files.newInputStream(local)
                                : game.getJarEntry(type + ".class") == null ? null : game.getInputStream(game.getJarEntry(type + ".class"));
                        if (stream == null) inherited = new String[0];
                        else try (InputStream in = stream) {
                            ClassReader reader = new ClassReader(in);
                            List<String> list = new ArrayList<>();
                            if (reader.getSuperName() != null) list.add(reader.getSuperName());
                            list.addAll(Arrays.asList(reader.getInterfaces())); inherited = list.toArray(new String[0]);
                        }
                        parents.put(type, inherited);
                    } catch (IOException failure) { throw new UncheckedIOException(failure); }
                }
                for (String parent : inherited) { value = member(parent, name, desc, seen); if (value != null) return value; }
                return null;
            }
            @Override public String mapMethodName(String type, String name, String desc) {
                if (name.startsWith("<")) return name;
                String result = member(type, name, desc, new HashSet<String>()); return result == null ? name : result;
            }
            @Override public String mapFieldName(String type, String name, String desc) {
                String result = member(type, name, "", new HashSet<String>()); return result == null ? name : result;
            }
        };
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes(); attributes.putValue("Manifest-Version", "1.0");
        attributes.putValue("Premain-Class", "top.luotiany1.mcqq.crossplay.LegacyAgent");
        attributes.putValue("Agent-Class", "top.luotiany1.mcqq.crossplay.LegacyAgent");
        attributes.putValue("Can-Retransform-Classes", "true");
        attributes.putValue("Implementation-Version", "0.4.3");
        Set<String> emitted = new HashSet<>();
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(Paths.get(args[4])), manifest)) {
            out.putNextEntry(new JarEntry("META-INF/licenses/ASM.txt")); out.write(Files.readAllBytes(Paths.get(args[6]))); out.closeEntry();
            try (java.util.stream.Stream<Path> files = Files.walk(input)) {
                for (Path file : (Iterable<Path>)files.filter(Files::isRegularFile)::iterator) {
                    if (!file.toString().endsWith(".class")) continue;
                    emit(Files.readAllBytes(file), remapper, out, emitted);
                }
            }
            // Only ASM core is needed at runtime. commons stays a build-time dependency.
            try (JarFile asm = new JarFile(args[5])) {
                Enumeration<JarEntry> entries = asm.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (!entry.getName().startsWith("org/objectweb/asm/") || !entry.getName().endsWith(".class")) continue;
                    try (InputStream stream = asm.getInputStream(entry)) { emit(read(stream), remapper, out, emitted); }
                }
            }
        } finally { game.close(); }
        System.out.println("Reobfuscated own Java 8 classes; shaded ASM core; no Minecraft classes included");
    }
    private static void emit(byte[] bytes, Remapper remapper, JarOutputStream out, Set<String> emitted) throws IOException {
        ClassReader reader = new ClassReader(bytes); ClassWriter writer = new ClassWriter(0);
        reader.accept(new ClassRemapper(writer, remapper), 0);
        String name = remapper.mapType(reader.getClassName()) + ".class";
        if (!emitted.add(name)) throw new IOException("Duplicate class: " + name);
        out.putNextEntry(new JarEntry(name)); out.write(writer.toByteArray()); out.closeEntry();
    }
    private static byte[] read(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buffer = new byte[8192];
        for (int count; (count = input.read(buffer)) >= 0;) out.write(buffer, 0, count); return out.toByteArray();
    }
}
