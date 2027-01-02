import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import com.google.gson.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Validates generated callback descriptors and SRG refmaps against the actual Forge classes. */
public final class VerifyCompatibilityHooks {
    private static Object value(AnnotationNode annotation, String key, Object fallback) {
        if (annotation != null && annotation.values != null) for (int i = 0; i < annotation.values.size(); i += 2)
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        return fallback;
    }
    private static AnnotationNode annotation(MethodNode method, String suffix) {
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations))
            if (list != null) for (AnnotationNode item : list) if (item.desc.endsWith('/' + suffix + ';')) return item;
        return null;
    }
    private static ClassNode read(ZipFile jar, String name) throws IOException {
        var entry = jar.getEntry(name + ".class"); if (entry == null) throw new AssertionError("Missing actual class " + name);
        ClassNode result = new ClassNode(); new ClassReader(jar.getInputStream(entry)).accept(result, ClassReader.SKIP_CODE); return result;
    }
    private static void check(boolean result, String message) { if (!result) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        Properties names = new Properties(); try (InputStream input = Files.newInputStream(Path.of(args[3]))) { names.load(input); }
        JsonObject mappings = JsonParser.parseString(Files.readString(Path.of(args[4]))).getAsJsonObject().getAsJsonObject("mappings");
        int verified = 0;
        try (ZipFile own = new ZipFile(args[0]); ZipFile actual = new ZipFile(args[1])) {
            for (String simple : List.of("ChatComponentMixin", "ChatScreenMixin")) {
                String name = "top/luotiany1/mcqq/images/" + args[2] + "/mixin/" + simple;
                ClassNode mixin = read(own, name);
                AnnotationNode mixinAnnotation = null;
                for (List<AnnotationNode> list : Arrays.asList(mixin.visibleAnnotations, mixin.invisibleAnnotations))
                    if (list != null) for (AnnotationNode item : list) if (item.desc.endsWith("/Mixin;")) mixinAnnotation = item;
                var targets = (List<?>)value(mixinAnnotation, "value", List.of()); check(targets.size() == 1, "Ambiguous target");
                String owner = ((Type)targets.get(0)).getInternalName(); ClassNode target = read(actual, owner);
                for (MethodNode handler : mixin.methods) {
                    AnnotationNode shadow = annotation(handler, "Shadow");
                    if (shadow != null) {
                        check(target.methods.stream().anyMatch(m -> m.name.equals(handler.name) && m.desc.equals(handler.desc)), "Missing shadow " + handler.name);
                        String mapped = mappings.getAsJsonObject(name).get(handler.name + handler.desc).getAsString();
                        check(((List<?>)value(shadow, "aliases", List.of())).stream().anyMatch(alias -> mapped.equals('L' + owner + ';' + alias + handler.desc)), "Wrong production shadow alias " + mapped);
                    }
                    AnnotationNode inject = annotation(handler, "Inject"); if (inject == null) continue;
                    check(value(inject, "require", 1).equals(1), "Required target relaxed");
                    for (Object selected : (List<?>)value(inject, "method", List.of())) {
                        String selector = (String)selected;
                        List<MethodNode> found = target.methods.stream().filter(m -> selector.equals(m.name + m.desc)).toList();
                        check(found.size() == 1, "Missing/ambiguous target " + owner + '.' + selector);
                        MethodNode method = found.get(0); Type[] parameters = Type.getArgumentTypes(method.desc), callback = Type.getArgumentTypes(handler.desc);
                        check(callback.length == parameters.length + 1, "Wrong callback arity " + handler.name);
                        for (int i = 0; i < parameters.length; i++) check(parameters[i].equals(callback[i]), "Wrong callback argument " + handler.name + ':' + i);
                        String ci = Type.getReturnType(method.desc).equals(Type.VOID_TYPE) ? "CallbackInfo" : "CallbackInfoReturnable";
                        check(callback[callback.length - 1].getInternalName().endsWith('/' + ci), "Wrong callback result " + handler.name);
                        String mapped = names.getProperty("m|" + owner.replace('/', '.') + '|' + method.name);
                        String reflected = mappings.getAsJsonObject(name).get(selector).getAsString();
                        check(Arrays.stream(mapped.split(",")).anyMatch(symbol -> reflected.equals('L' + owner + ';' + symbol + method.desc)), "Wrong SRG injection selector " + reflected);
                        verified++;
                    }
                }
            }
            String chat = "net.minecraft.client.gui.components.ChatComponent";
            ClassNode actualChat = read(actual, chat.replace('.', '/'));
            for (String member : List.of("getScale", "getLineHeight", "getWidth", "getLinesPerPage",
                    args[2].equals("forge1201") ? "refreshTrimmedMessage" : "refreshTrimmedMessages")) {
                check(actualChat.methods.stream().anyMatch(m -> m.name.equals(member)), "Missing reflective chat API " + member);
                check(names.containsKey("m|" + chat + '|' + member), "Missing production reflection symbol " + member);
            }
            String literal = args[2].equals("forge1201") ? "net/minecraft/network/chat/contents/LiteralContents" : "net/minecraft/network/chat/contents/PlainTextContents";
            read(actual, literal);
            ClassNode graphics = read(actual, "net/minecraft/client/gui/GuiGraphics");
            String blit = args[2].equals("forge1201") ? "(Lnet/minecraft/resources/ResourceLocation;IIIIFFIIII)V"
                    : "(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIIII)V";
            check(graphics.methods.stream().anyMatch(method -> method.name.equals("blit") && method.desc.equals(blit)), "Missing actual texture blit API");
            ClassNode nativeImage = read(actual, "com/mojang/blaze3d/platform/NativeImage");
            check(nativeImage.methods.stream().anyMatch(method -> method.name.equals("read") && method.desc.equals("([B)Lcom/mojang/blaze3d/platform/NativeImage;")), "Missing native image upload API");
            ClassNode dynamic = read(actual, "net/minecraft/client/renderer/texture/DynamicTexture");
            String constructor = args[2].equals("forge1201") ? "(Lcom/mojang/blaze3d/platform/NativeImage;)V"
                    : "(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/platform/NativeImage;)V";
            check(dynamic.methods.stream().anyMatch(method -> method.name.equals("<init>") && method.desc.equals(constructor)), "Missing actual DynamicTexture constructor");
        }
        check(verified == 7, "Unexpected hook count " + verified);
        System.out.println("PASS " + args[2] + ": seven real injection targets/callbacks, public shadow, exact SRG refmap and reflective chat APIs");
    }
}
