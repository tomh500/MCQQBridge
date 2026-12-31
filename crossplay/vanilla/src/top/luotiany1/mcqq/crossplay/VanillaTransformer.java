package top.luotiany1.mcqq.crossplay;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeTransform;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;

/** Kept independent of Minecraft so JVMTI can load it before the game classes. */
public final class VanillaTransformer {
    private static final ClassDesc HOOKS = ClassDesc.of("top.luotiany1.mcqq.crossplay.VanillaHooks");
    private static final ClassDesc OBJECT = ClassDesc.of("java.lang.Object");

    public static byte[] transform(String name, byte[] bytes) {
        String method;
        String descriptor;
        switch (name) {
            case "net/minecraft/client/Minecraft" -> {
                method = "tick";
                descriptor = "()V";
            }
            case "net/minecraft/network/protocol/common/custom/DiscardedPayload" -> {
                method = "codec";
                descriptor = "(Lnet/minecraft/resources/Identifier;I)Lnet/minecraft/network/codec/StreamCodec;";
            }
            case "net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl" -> {
                method = "handleCustomPayload";
                descriptor = "(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V";
            }
            default -> { return null; }
        }
        var cf = ClassFile.of();
        var model = cf.parse(bytes);
        long matches = model.methods().stream().filter(m -> m.methodName().equalsString(method)
                && m.methodType().equalsString(descriptor) && m.code().isPresent()).count();
        if (matches != 1) throw new IllegalStateException("Unsupported Minecraft hook: " + name);
        return cf.transformClass(model, ClassTransform.transformingMethodBodies(
                m -> m.methodName().equalsString(method) && m.methodType().equalsString(descriptor),
                new CodeTransform() {
                    @Override public void atStart(CodeBuilder b) {
                        if (method.equals("tick")) {
                            b.invokestatic(HOOKS, "tick", MethodTypeDesc.ofDescriptor("()V"));
                        } else if (method.equals("codec")) {
                            var original = b.newLabel();
                            b.aload(0).iload(1).invokestatic(HOOKS, "codec",
                                    MethodTypeDesc.of(OBJECT, OBJECT, ClassDesc.ofDescriptor("I")))
                                    .dup().ifnull(original).checkcast(ClassDesc.of("net.minecraft.network.codec.StreamCodec"))
                                    .areturn().labelBinding(original).pop();
                        } else {
                            var original = b.newLabel();
                            b.aload(0).aload(1).invokestatic(HOOKS, "receive",
                                    MethodTypeDesc.of(ClassDesc.ofDescriptor("Z"), OBJECT, OBJECT))
                                    .ifeq(original).return_().labelBinding(original);
                        }
                    }
                    @Override public void accept(CodeBuilder b, java.lang.classfile.CodeElement e) { b.with(e); }
                }));
    }
}
