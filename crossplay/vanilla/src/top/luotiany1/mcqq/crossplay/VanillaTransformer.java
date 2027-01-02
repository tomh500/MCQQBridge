package top.luotiany1.mcqq.crossplay;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.Map;

/** No game classes are linked while the native agent prepares its transformer. */
public final class VanillaTransformer {
    private static final ClassDesc HOOKS = ClassDesc.of("top.luotiany1.mcqq.crossplay.VanillaHooks");
    private static final ClassDesc OBJECT = ClassDesc.of("java.lang.Object");
    private static final ClassDesc STRING = ClassDesc.of("java.lang.String");
    private static final ClassDesc BOOL = java.lang.constant.ConstantDescs.CD_boolean;
    private static final ClassDesc IMAGES = ClassDesc.of("top.luotiany1.mcqq.crossplay.VanillaImages");

    public static boolean target(String name) {
        if (name == null) return false;
        return name.equals("net/minecraft/client/Minecraft")
                || name.equals("net/minecraft/network/protocol/common/custom/DiscardedPayload")
                || name.equals("net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl")
                || name.equals("net/minecraft/client/resources/language/ClientLanguage")
                || name.equals("net/minecraft/client/gui/components/ChatComponent")
                || name.equals("net/minecraft/client/gui/screens/ChatScreen")
                || name.equals("net/minecraft/client/gui/components/events/ContainerEventHandler")
                || name.equals("net/minecraft/client/gui/GuiGraphicsExtractor");
    }

    public static byte[] transform(String name, byte[] bytes) {
        if (!target(name)) return null;
        var cf = ClassFile.of();
        var model = cf.parse(bytes);
        String deferred = model.methods().stream().filter(m -> m.methodName().equalsString("extractDeferredElements")
                && (m.methodType().equalsString("()V") || m.methodType().equalsString("(IIF)V")))
                .map(m -> m.methodType().stringValue()).findFirst().orElse("()V");
        String render = model.methods().stream().filter(m -> m.methodName().equalsString("extractRenderState"))
                .map(m -> m.methodType().stringValue()).findFirst().orElse("");
        Map<String, String> methods = switch (name) {
            case "net/minecraft/client/gui/components/ChatComponent" -> Map.of("addMessage",
                    "(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
                    "extractRenderState", render);
            case "net/minecraft/client/gui/screens/ChatScreen" -> Map.of("extractRenderState", render,
                    "mouseClicked", "(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z", "mouseScrolled", "(DDDD)Z",
                    "keyPressed", "(Lnet/minecraft/client/input/KeyEvent;)Z", "removed", "()V");
            case "net/minecraft/client/gui/components/events/ContainerEventHandler" -> Map.of("mouseReleased", "(Lnet/minecraft/client/input/MouseButtonEvent;)Z");
            case "net/minecraft/client/resources/language/ClientLanguage" -> Map.of("getOrDefault", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
            case "net/minecraft/client/gui/GuiGraphicsExtractor" -> Map.of("extractDeferredElements", deferred);
            case "net/minecraft/client/Minecraft" -> Map.of("tick", "()V", "close", "()V");
            case "net/minecraft/network/protocol/common/custom/DiscardedPayload" -> Map.of("codec",
                    "(Lnet/minecraft/resources/Identifier;I)Lnet/minecraft/network/codec/StreamCodec;");
            case "net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl" -> Map.of("handleCustomPayload",
                    "(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V");
            default -> Map.of();
        };
        if (methods.isEmpty()) return null;
        long count = model.methods().stream().filter(m -> m.code().isPresent()
                && m.methodType().equalsString(methods.getOrDefault(m.methodName().stringValue(), ""))).count();
        if (count != methods.size()) throw new IllegalStateException("Unsupported Minecraft hook: " + name);
        return cf.transformClass(model, (builder, element) -> {
                    if (!(element instanceof java.lang.classfile.MethodModel originalMethod)
                            || !originalMethod.methodType().equalsString(methods.getOrDefault(originalMethod.methodName().stringValue(), ""))) {
                        builder.with(element);
                        return;
                    }
                    String method = originalMethod.methodName().stringValue();
                    builder.transformMethod(originalMethod, java.lang.classfile.MethodTransform.transformingCode(new CodeTransform() {
                        @Override public void atStart(CodeBuilder b) {
                            if (method.equals("addMessage")) {
                                b.aload(1).invokestatic(IMAGES, "prepare", MethodTypeDesc.of(OBJECT, OBJECT))
                                        .checkcast(ClassDesc.of("net.minecraft.network.chat.Component")).astore(1);
                            } else if (method.equals("mouseClicked") || method.equals("keyPressed") || method.equals("mouseReleased")) {
                                var original = b.newLabel();
                                boolean release = method.equals("mouseReleased");
                                b.aload(release ? 0 : 1).invokestatic(IMAGES, release ? "release" : method.equals("keyPressed") ? "key" : "click",
                                        MethodTypeDesc.of(BOOL, OBJECT)).ifeq(original).iconst_1().ireturn().labelBinding(original);
                            } else if (method.equals("mouseScrolled")) {
                                var original = b.newLabel();
                                b.dload(1).dload(3).dload(7).invokestatic(IMAGES, "scroll", MethodTypeDesc.ofDescriptor("(DDD)Z"))
                                        .ifeq(original).iconst_1().ireturn().labelBinding(original);
                            } else if (method.equals("removed")) {
                                b.invokestatic(IMAGES, "closeViewer", MethodTypeDesc.ofDescriptor("()V"));
                            } else if (name.equals("net/minecraft/client/resources/language/ClientLanguage")) {
                                var original = b.newLabel();
                                b.aload(1).invokestatic(HOOKS, "translation", MethodTypeDesc.of(STRING, STRING))
                                        .dup().ifnull(original).areturn().labelBinding(original).pop();
                            } else if (method.equals("extractDeferredElements")) {
                                b.aload(0).invokestatic(HOOKS, "draw", MethodTypeDesc.of(java.lang.constant.ConstantDescs.CD_void, OBJECT));
                            } else if (method.equals("codec")) {
                                var original = b.newLabel();
                                b.aload(0).iload(1).invokestatic(HOOKS, "codec", MethodTypeDesc.of(OBJECT, OBJECT, ClassDesc.ofDescriptor("I")))
                                        .dup().ifnull(original).checkcast(ClassDesc.of("net.minecraft.network.codec.StreamCodec"))
                                        .areturn().labelBinding(original).pop();
                            } else if (method.equals("handleCustomPayload")) {
                                var original = b.newLabel();
                                b.aload(0).aload(1).invokestatic(HOOKS, "receive", MethodTypeDesc.of(BOOL, OBJECT, OBJECT));
                                b.ifeq(original).return_().labelBinding(original);
                            } else if (method.equals("close")) {
                                b.invokestatic(HOOKS, "close", MethodTypeDesc.ofDescriptor("()V"));
                            }
                        }
                        @Override public void accept(CodeBuilder b, CodeElement e) {
                            if (e instanceof ReturnInstruction r && r.opcode() == Opcode.RETURN) {
                                if (method.equals("tick")) b.invokestatic(HOOKS, "tick", MethodTypeDesc.ofDescriptor("()V"));
                                if (method.equals("extractRenderState")) b.aload(1).invokestatic(IMAGES,
                                        name.endsWith("ChatComponent") ? "render" : "viewer", MethodTypeDesc.of(java.lang.constant.ConstantDescs.CD_void, OBJECT));
                            }
                            b.with(e);
                        }
                    }));
                });
    }
}
