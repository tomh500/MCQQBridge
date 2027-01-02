package top.luotiany1.mcqq.crossplay;

import org.objectweb.asm.*;

/** Fixed 1.12.2 vanilla bytecode layouts. ASM is privately relocated when packaged. */
public final class LegacyTransformer {
    private static final String HOOKS = "top/luotiany1/mcqq/crossplay/LegacyHooks";
    private static final String IMAGES = "top/luotiany1/mcqq/crossplay/images/VanillaImageAdapter";
    public static boolean target(String name) { return "bib".equals(name) || "brz".equals(name) || "biq".equals(name) || "bjb".equals(name) || "bkn".equals(name); }
    public static byte[] transform(String name, byte[] bytes) {
        if (!target(name)) return null;
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        final int[] count = {0};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
                MethodVisitor output = super.visitMethod(access, method, desc, signature, exceptions);
                final String hook;
                if (name.equals("bib") && method.equals("t") && desc.equals("()V")) hook = "tick";
                else if (name.equals("bib") && method.equals("n") && desc.equals("()V")) hook = "close";
                else if (name.equals("brz") && method.equals("a") && desc.equals("(Liw;)V")) hook = "receive";
                else if (name.equals("biq") && method.equals("a") && desc.equals("(F)V")) hook = "draw";
                else if (name.equals("bjb") && method.equals("a") && desc.equals("(Lhh;I)V")) hook = "imagePrepare";
                else if (name.equals("bkn") && method.equals("a") && desc.equals("(IIF)V")) hook = "imageViewer";
                else if (name.equals("bkn") && method.equals("a") && desc.equals("(III)V")) hook = "imageClick";
                else if (name.equals("bkn") && method.equals("a") && desc.equals("(CI)V")) hook = "imageKey";
                else return output;
                count[0]++;
                return new MethodVisitor(Opcodes.ASM9, output) {
                    @Override public void visitCode() {
                        super.visitCode();
                        if (hook.equals("close")) super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, hook, "()V", false);
                        if (hook.equals("imagePrepare")) {
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,IMAGES,"prepare","(Ljava/lang/Object;)Ljava/lang/Object;",false);
                            super.visitTypeInsn(Opcodes.CHECKCAST,"hh"); super.visitVarInsn(Opcodes.ASTORE,1);
                        }
                        if (hook.equals("imageClick") || hook.equals("imageKey")) {
                            if(hook.equals("imageClick")) {
                                super.visitVarInsn(Opcodes.ILOAD,1); super.visitVarInsn(Opcodes.ILOAD,2); super.visitVarInsn(Opcodes.ILOAD,3);
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,IMAGES,"click","(III)Z",false);
                            } else {
                                super.visitVarInsn(Opcodes.ILOAD,2);
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,IMAGES,"key","(I)Z",false);
                            }
                            Label original=new Label(); super.visitJumpInsn(Opcodes.IFEQ,original);
                            super.visitInsn(Opcodes.RETURN); super.visitLabel(original); super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                        }
                        if (hook.equals("receive")) {
                            super.visitVarInsn(Opcodes.ALOAD, 0); super.visitVarInsn(Opcodes.ALOAD, 1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, hook, "(Ljava/lang/Object;Ljava/lang/Object;)Z", false);
                            Label original = new Label(); super.visitJumpInsn(Opcodes.IFEQ, original);
                            super.visitInsn(Opcodes.RETURN); super.visitLabel(original);
                            super.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
                        }
                    }
                    @Override public void visitInsn(int opcode) {
                        if (opcode == Opcodes.RETURN && (hook.equals("tick") || hook.equals("draw")))
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, hook, "()V", false);
                        if(opcode==Opcodes.RETURN && hook.equals("imageViewer")) super.visitMethodInsn(Opcodes.INVOKESTATIC,IMAGES,"viewer","()V",false);
                        super.visitInsn(opcode);
                    }
                };
            }
        }, 0);
        if (count[0] != (name.equals("bib") ? 2 : name.equals("bkn") ? 3 : 1)) throw new IllegalStateException("Unsupported 1.12.2 class layout: " + name);
        return writer.toByteArray();
    }
}
