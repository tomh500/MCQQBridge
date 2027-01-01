import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** Checks compiled injection selectors and callback signatures against actual client classes. */
public final class VerifyModernHooks {
    private static Object value(AnnotationNode annotation, String name, Object fallback) {
        if (annotation.values != null) {
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (annotation.values.get(i).equals(name)) return annotation.values.get(i + 1);
            }
        }
        return fallback;
    }

    private static AnnotationNode annotation(List<AnnotationNode> annotations, String suffix) {
        if (annotations != null) {
            for (AnnotationNode annotation : annotations) {
                if (annotation.desc.endsWith("/" + suffix + ";")) return annotation;
            }
        }
        return null;
    }

    private static ClassNode read(ZipFile jar, String name) throws IOException {
        var entry = jar.getEntry(name + ".class");
        if (entry == null) throw new AssertionError("Missing class: " + name);
        ClassNode result = new ClassNode();
        new ClassReader(jar.getInputStream(entry)).accept(result, ClassReader.SKIP_CODE);
        return result;
    }

    private static void verify(ZipFile mod, ZipFile client, String simpleName) throws IOException {
        ClassNode mixin = read(mod, "top/luotiany1/mcqq/images/mixin/" + simpleName);
        AnnotationNode targetAnnotation = annotation(mixin.invisibleAnnotations, "Mixin");
        if (targetAnnotation == null) targetAnnotation = annotation(mixin.visibleAnnotations, "Mixin");
        var targets = (List<?>) value(targetAnnotation, "value", List.of());
        if (targets.size() != 1) throw new AssertionError("Expected one mixin target");
        ClassNode target = read(client, ((Type) targets.getFirst()).getInternalName());
        Map<String, Integer> groups = new HashMap<>();
        int total = 0;
        for (MethodNode handler : mixin.methods) {
            AnnotationNode inject = annotation(handler.visibleAnnotations, "Inject");
            if (inject == null) inject = annotation(handler.invisibleAnnotations, "Inject");
            AnnotationNode shadow = annotation(handler.visibleAnnotations, "Shadow");
            if (shadow == null) shadow = annotation(handler.invisibleAnnotations, "Shadow");
            if (shadow != null && target.methods.stream().noneMatch(
                    method -> method.name.equals(handler.name) && method.desc.equals(handler.desc))) {
                throw new AssertionError("Missing shadow: " + handler.name + handler.desc);
            }
            if (inject == null) continue;
            AnnotationNode group = annotation(handler.invisibleAnnotations, "Group");
            if (group == null) group = annotation(handler.visibleAnnotations, "Group");
            String groupName = group == null ? null : (String) value(group, "name", "");
            if (groupName != null) {
                if (!value(group, "min", -1).equals(1) || !value(group, "max", -1).equals(1)) {
                    throw new AssertionError("Version hooks must require exactly one match");
                }
                groups.putIfAbsent(groupName, 0);
            }
            List<MethodNode> matches = new ArrayList<>();
            for (Object selector : (List<?>) value(inject, "method", List.of())) {
                String text = (String) selector;
                for (MethodNode method : target.methods) {
                    if (text.equals(method.name) || text.equals(method.name + method.desc)) matches.add(method);
                }
            }
            int required = (int) value(inject, "require", 1);
            if (matches.isEmpty() && required != 0) {
                throw new AssertionError("Missing injection target: " + simpleName + "." + handler.name);
            }
            for (MethodNode method : matches) {
                Type[] actual = Type.getArgumentTypes(handler.desc);
                Type[] expected = Type.getArgumentTypes(method.desc);
                String callback = Type.getReturnType(method.desc).equals(Type.VOID_TYPE)
                        ? "CallbackInfo" : "CallbackInfoReturnable";
                if (actual.length != expected.length + 1
                        || !actual[actual.length - 1].getClassName().endsWith("." + callback)) {
                    throw new AssertionError("Wrong callback signature: " + handler.name + handler.desc);
                }
                for (int i = 0; i < expected.length; i++) {
                    if (!expected[i].equals(actual[i])) {
                        throw new AssertionError("Wrong argument in " + handler.name + " at " + i);
                    }
                }
            }
            if (groupName != null) groups.merge(groupName, matches.size(), Integer::sum);
            total += matches.size();
        }
        groups.forEach((name, count) -> {
            if (count != 1) throw new AssertionError("Group " + name + " matched " + count + " methods");
        });
        if (total == 0) throw new AssertionError("No injection targets verified");
        System.out.println("PASS: " + simpleName + ", " + total + " callbacks");
    }

    public static void main(String[] args) throws IOException {
        try (ZipFile mod = new ZipFile(args[0])) {
            for (int i = 1; i < args.length; i++) {
                System.out.println("Client: " + Path.of(args[i]).getFileName());
                try (ZipFile client = new ZipFile(args[i])) {
                    for (String name : List.of("ChatComponentMixin", "ChatScreenMixin", "MinecraftMixin")) {
                        verify(mod, client, name);
                    }
                }
            }
        }
    }
}
