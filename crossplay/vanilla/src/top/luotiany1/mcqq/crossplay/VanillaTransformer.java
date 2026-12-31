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

    public static byte[] transform(String name, byte[] bytes) {
        Map<String, String> methods = switch (name) {
            case "net/minecraft/client/Minecraft" -> Map.of("tick", "()V", "close", "()V");
            case "net/minecraft/network/protocol/common/custom/DiscardedPayload" -> Map.of("codec",
                    "(Lnet/minecraft/resources/Identifier;I)Lnet/minecraft/network/codec/StreamCodec;");
            case "net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl" -> Map.of("handleCustomPayload",
                    "(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V");
            case "net/minecraft/client/multiplayer/ClientPacketListener" -> Map.of("sendCommand", "(Ljava/lang/String;)V");
            case "net/minecraft/client/gui/Hud" -> {
                String descriptor = ClassFile.of().parse(bytes).methods().stream()
                        .filter(m -> m.methodName().equalsString("extractChat")).findFirst().orElseThrow()
                        .methodType().stringValue();
                if (!java.util.Set.of("(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
                        "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V").contains(descriptor))
                    throw new IllegalStateException("Unsupported HUD layout");
                yield Map.of("extractChat", descriptor);
            }
            case "net/minecraft/client/resources/language/ClientLanguage" -> Map.of(
                    "getOrDefault", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", "has", "(Ljava/lang/String;)Z");
            default -> Map.of();
        };
        if (methods.isEmpty()) return null;
        var cf = ClassFile.of();
        var model = cf.parse(bytes);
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
                            if (method.equals("codec")) {
                                var original = b.newLabel();
                                b.aload(0).iload(1).invokestatic(HOOKS, "codec", MethodTypeDesc.of(OBJECT, OBJECT, ClassDesc.ofDescriptor("I")))
                                        .dup().ifnull(original).checkcast(ClassDesc.of("net.minecraft.network.codec.StreamCodec"))
                                        .areturn().labelBinding(original).pop();
                            } else if (method.equals("handleCustomPayload") || method.equals("sendCommand")) {
                                var original = b.newLabel();
                                if (method.equals("handleCustomPayload")) b.aload(0).aload(1).invokestatic(HOOKS, "receive", MethodTypeDesc.of(BOOL, OBJECT, OBJECT));
                                else b.aload(1).invokestatic(HOOKS, "command", MethodTypeDesc.of(BOOL, STRING));
                                b.ifeq(original).return_().labelBinding(original);
                            } else if (method.equals("getOrDefault") || method.equals("has")) {
                                var original = b.newLabel();
                                b.aload(1).invokestatic(HOOKS, "translation", MethodTypeDesc.of(STRING, STRING));
                                if (method.equals("getOrDefault")) b.dup().ifnull(original).areturn().labelBinding(original).pop();
                                else b.ifnull(original).iconst_1().ireturn().labelBinding(original);
                            } else if (method.equals("close")) {
                                b.invokestatic(HOOKS, "close", MethodTypeDesc.ofDescriptor("()V"));
                            }
                        }
                        @Override public void accept(CodeBuilder b, CodeElement e) {
                            if (e instanceof ReturnInstruction r && r.opcode() == Opcode.RETURN) {
                                if (method.equals("tick")) b.invokestatic(HOOKS, "tick", MethodTypeDesc.ofDescriptor("()V"));
                                if (method.equals("extractChat")) b.aload(1).invokestatic(HOOKS, "draw", MethodTypeDesc.of(ClassDesc.ofDescriptor("V"), OBJECT));
                            }
                            b.with(e);
                        }
                    }));
                });
    }
}
