package top.luotiany1.mcqq.crossplay;

import java.lang.instrument.*;
import java.security.ProtectionDomain;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ScreenShotHelper;
import top.luotiany1.mcqq.vanilla.internal.asm.*;

public final class LegacyRuntimeGameTest {
    private static int ticks;
    private static boolean finished;
    private static final long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.MINUTES.toNanos(3);
    public static void premain(String options,Instrumentation instrumentation) throws Exception {
        instrumentation.addTransformer(new ClassFileTransformer() {
            public byte[] transform(ClassLoader loader,String name,Class<?> type,ProtectionDomain domain,byte[] bytes) {
                if(!"bib".equals(name)) return null;
                ClassReader reader=new ClassReader(bytes);
                ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
                reader.accept(new ClassVisitor(Opcodes.ASM9,writer) {
                    public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions) {
                        MethodVisitor output=super.visitMethod(access,name,descriptor,signature,exceptions);
                        if(!name.equals("t") || !descriptor.equals("()V")) return output;
                        return new MethodVisitor(Opcodes.ASM9,output) {
                            public void visitInsn(int opcode) {
                                if(opcode==Opcodes.RETURN) super.visitMethodInsn(Opcodes.INVOKESTATIC,"top/luotiany1/mcqq/crossplay/LegacyRuntimeGameTest","tick","()V",false);
                                super.visitInsn(opcode);
                            }
                        };
                    }
                },0);
                return writer.toByteArray();
            }
        },true);
        for(Class<?> type:instrumentation.getAllLoadedClasses()) if(type.getName().equals("bib")) instrumentation.retransformClasses(type);
        System.out.println("VANILLA_LEGACY_QA installed");
    }
    public static void tick() {
        if(finished) return;
        Minecraft client=Minecraft.getMinecraft();
        try {
            if(System.nanoTime()-deadline>=0) throw new AssertionError("Title screen timeout");
            if(!"ready".equals(System.getProperty("vanillamaster.status")) || client.currentScreen==null) return;
            ticks++;
            if(ticks==40) {
                if(!LegacyRawInput.installed()) { ticks--; return; }
                if(!VanillaModules.json().contains("galvoice") || !VanillaModules.json().contains("mcqq-images")) throw new AssertionError("Missing native modules: "+VanillaModules.json());
                NativeVoiceBindings.openSettings();
                top.luotiany1.rawinput.NativeControl.setEnabled(false);
                if(top.luotiany1.rawinput.NativeControl.enabled()) throw new AssertionError("Raw input disable failed");
                top.luotiany1.rawinput.NativeControl.setEnabled(true);
                if(!top.luotiany1.rawinput.NativeControl.enabled()) throw new AssertionError("Raw input enable failed");
            }
            if(ticks==70) {
                if(!client.currentScreen.getClass().getName().endsWith("LegacyVoiceScreen")) throw new AssertionError("Voice settings missing");
                screenshot(client,"VanillaMaster-voice.png");
                client.displayGuiScreen(null);
                LegacyOverlay.send("{\"id\":\"qa\",\"title\":\"VanillaMaster Java UI\",\"interactive\":true,\"width\":340,\"height\":180,\"items\":[{\"type\":\"text\",\"text\":\"GalVoice + MCQQImages ready\",\"x\":15,\"y\":40},{\"type\":\"progress\",\"x\":15,\"y\":70,\"width\":300,\"value\":3,\"maximum\":4}]}".getBytes(StandardCharsets.UTF_8));
            }
            if(ticks==100) screenshot(client,"VanillaMaster-java-ui.png");
            if(ticks==120) LegacyHooks.openModules();
            if(ticks==150) screenshot(client,"VanillaMaster-modules.png");
            if(ticks==170) finish(client,"PASS: real vanilla 1.12.2, voice/images JNI, RawInput installed/toggle, Java settings/custom UI/module list rendered");
        } catch(Throwable failure) { failure.printStackTrace(); finish(client,"FAIL: "+failure); }
    }
    private static void screenshot(Minecraft client,String name) {
        ScreenShotHelper.saveScreenshot(client.mcDataDir,name,client.displayWidth,client.displayHeight,client.getFramebuffer());
    }
    private static void finish(Minecraft client,String result) {
        finished=true; System.out.println("VANILLA_LEGACY_QA "+result);
        try { Files.write(new File(client.mcDataDir,"qa-result.txt").toPath(),result.getBytes(StandardCharsets.UTF_8)); }
        catch(Exception failure) { failure.printStackTrace(); }
        client.shutdown();
    }
}
