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
                            }
                            b.with(e);
                        }
                    }));
                });
    }
}
