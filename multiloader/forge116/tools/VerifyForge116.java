import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.*;

/** Checks actual Forge36 member links, production remapping, event binding and Java8 bytecode. */
public final class VerifyForge116 {
    private static final Map<String, ClassNode> nodes = new HashMap<>();
    private static final Map<String, String> classes = new HashMap<>(), methods = new HashMap<>(), fields = new HashMap<>();
    private static ZipFile actual;
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static ClassNode node(String name) throws IOException {
        if (nodes.containsKey(name)) return nodes.get(name);
        var entry = actual.getEntry(name + ".class"); if (entry == null) return null;
        ClassNode result = new ClassNode(); new ClassReader(actual.getInputStream(entry)).accept(result, ClassReader.SKIP_CODE); nodes.put(name, result); return result;
    }
    private static String member(String owner, String name, String descriptor, boolean field) throws IOException {
        Map<String, String> table = field ? fields : methods;
        String direct = table.get(owner + '|' + name + (field ? "" : descriptor)); if (direct != null) return direct;
        ClassNode type = node(owner); if (type == null) return name;
        if (type.superName != null) { String found = member(type.superName, name, descriptor, field); if (!found.equals(name)) return found; }
        for (String parent : type.interfaces) { String found = member(parent, name, descriptor, field); if (!found.equals(name)) return found; }
        return name;
    }
    private static boolean exists(String owner, String name, String descriptor, boolean field) throws IOException {
        ClassNode type = node(owner); if (type == null) return false;
        if (field ? type.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(descriptor)) : type.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(descriptor))) return true;
        if (type.superName != null && exists(type.superName, name, descriptor, field)) return true;
        for (String parent : type.interfaces) if (exists(parent, name, descriptor, field)) return true; return false;
    }
    private static void mappings(Path path) throws IOException {
        InputStream input = Files.newInputStream(path); if (path.toString().endsWith(".gz")) input = new GZIPInputStream(input);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8))) {
            String owner = "";
            for (String line; (line = reader.readLine()) != null;) {
                if (line.startsWith("tsrg2 ") || line.isBlank() || line.startsWith("\t\t")) continue;
                String[] f = line.trim().split("\\s+");
                if (!line.startsWith("\t")) { owner = f[0]; classes.put(f[0], f[1]); }
                else if (f.length >= 3 && f[1].startsWith("(")) methods.put(owner + '|' + f[0] + f[1], f[2]);
                else if (f.length >= 2) fields.put(owner + '|' + f[0], f[1]);
            }
        }
    }
    private static Set<String> calls(ZipFile jar, boolean mapped, Remapper descriptors) throws IOException {
        Set<String> result = new HashSet<>(); var entries = jar.entries(); int subscribers = 0;
        while (entries.hasMoreElements()) {
            var entry = entries.nextElement(); if (!entry.getName().endsWith(".class")) continue;
            ClassNode own = new ClassNode(); new ClassReader(jar.getInputStream(entry)).accept(own, 0);
            check(own.version <= 52, "Adapter is not Java8: " + own.name);
            for (MethodNode method : own.methods) {
                if (!mapped && method.visibleAnnotations != null && method.visibleAnnotations.stream().anyMatch(a -> a.desc.endsWith("/SubscribeEvent;"))) {
                    Type[] event = Type.getArgumentTypes(method.desc); check(event.length == 1 && node(event[0].getInternalName()) != null, "Invalid event subscriber"); subscribers++;
                }
                for (AbstractInsnNode instruction : method.instructions) {
                    String owner, name, descriptor; boolean field;
                    if (instruction instanceof MethodInsnNode call) { owner = call.owner; name = call.name; descriptor = call.desc; field = false; }
                    else if (instruction instanceof FieldInsnNode call) { owner = call.owner; name = call.name; descriptor = call.desc; field = true; }
                    else continue;
                    if (!owner.startsWith("net/minecraft/") && !owner.startsWith("com/mojang/")) continue;
                    if (!mapped) {
                        check(exists(owner, name, descriptor, field), "Missing actual member " + owner + '.' + name + descriptor);
                        result.add(classes.getOrDefault(owner, owner) + '|' + member(owner, name, descriptor, field) + '|' + (field ? descriptors.mapDesc(descriptor) : descriptors.mapMethodDesc(descriptor)));
                    } else result.add(owner + '|' + name + '|' + descriptor);
                }
            }
        }
        if (!mapped) check(subscribers == 7, "Expected seven Forge36 event subscribers, got " + subscribers);
        return result;
    }
    public static void main(String[] args) throws Exception {
        mappings(Path.of(args[3]));
        Remapper descriptors = new Remapper() { @Override public String map(String name) { return classes.getOrDefault(name, name); } };
        try (ZipFile own = new ZipFile(args[0]); ZipFile game = new ZipFile(args[1]); ZipFile srg = new ZipFile(args[2])) {
            actual = game;
            check(fields.get("net/minecraft/client/gui/NewChatGui|trimmedMessages").equals("field_146253_i"), "Wrong trimmedMessages reflection symbol");
            check(fields.get("net/minecraft/client/gui/NewChatGui|chatScrollbarPos").equals("field_146250_j"), "Wrong scrollbar reflection symbol");
            Set<String> expected = calls(own, false, descriptors), production = calls(srg, true, descriptors);
            for (String reference : expected) check(production.contains(reference), "Production remap missing " + reference);
            check(expected.stream().anyMatch(value -> value.contains("MatrixStack")), "No real MatrixStack graphics path");
            check(expected.stream().anyMatch(value -> value.startsWith("net/minecraft/client/gui/AbstractGui|") && value.contains("MatrixStack")), "No actual blit/fill calls");
            System.out.println("PASS Forge36: seven real event subscribers, " + expected.size() + " actual member/SRG links, MatrixStack drawing, private fields, all classes major52");
        }
    }
}
