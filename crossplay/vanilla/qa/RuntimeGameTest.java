package top.luotiany1.mcqq.crossplay;

import java.lang.classfile.*;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.*;
import java.lang.instrument.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.ProtectionDomain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/** A title-screen-only fixture. Never opens or creates a world or server. */
public final class RuntimeGameTest {
    private static final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(3);
    private static int ticks;
    private static volatile boolean saved;
    private static boolean finished;
    private static boolean observed;
    public static void premain(String options, Instrumentation instrumentation) throws Exception {
        instrumentation.addTransformer(new ClassFileTransformer() {
            @Override public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes) {
                if (!"net/minecraft/client/Minecraft".equals(name)) return null;
                return ClassFile.of().transformClass(ClassFile.of().parse(bytes), (builder, element) -> {
                    if (element instanceof MethodModel method && method.methodName().equalsString("tick") && method.methodType().equalsString("()V")) {
                        builder.transformMethod(method, MethodTransform.transformingCode((code, instruction) -> {
                            if (instruction instanceof ReturnInstruction ret && ret.opcode() == Opcode.RETURN)
                                code.invokestatic(ClassDesc.of(RuntimeGameTest.class.getName()), "tick", MethodTypeDesc.ofDescriptor("()V"));
                            code.with(instruction);
                        }));
                    } else builder.with(element);
                });
            }
        }, true);
        for (Class<?> type : instrumentation.getAllLoadedClasses()) {
            if (type.getName().equals("net.minecraft.client.Minecraft")) instrumentation.retransformClasses(type);
        }
        System.out.println("VANILLA_RUNTIME_QA installed");
    }
    public static void tick() {
        if (finished) return;
        Minecraft client = Minecraft.getInstance();
        try {
            if (!observed) { observed=true; System.out.println("VANILLA_RUNTIME_QA tick observed"); }
            if (System.nanoTime() - deadline >= 0) throw new AssertionError("Title screen timeout");
            if (client.gui.overlay() != null || !"ready".equals(System.getProperty("vanillamaster.status"))) return;
            ticks++;
            if (ticks == 40) {
                String modules=VanillaModules.json();
                if (!modules.contains("galvoice") || !modules.contains("mcqq-images")) throw new AssertionError("Native modules missing: " + modules);
                NativeVoiceBindings.openSettings();
            }
            if (ticks == 70) {
                String name=client.gui.screen().getClass().getName();
                if (!name.contains("VanillaVoice")) throw new AssertionError("Voice settings screen missing");
                Screenshot.grab(client.gameDirectory,"VanillaMaster-voice.png",client.gameRenderer.mainRenderTarget(),1, ignored -> saved=true);
            }
            if (ticks == 100 && saved) {
                client.gui.screen().onClose();
                JavaOverlay.send("{\"id\":\"qa\",\"title\":\"VanillaMaster Java UI\",\"interactive\":true,\"width\":340,\"height\":180,\"items\":[{\"type\":\"text\",\"text\":\"GalVoice + MCQQImages initialized\",\"x\":15,\"y\":35},{\"type\":\"progress\",\"text\":\"Protocol fixture\",\"x\":15,\"y\":65,\"width\":300,\"height\":18,\"value\":3,\"maximum\":4}]}".getBytes(StandardCharsets.UTF_8));
                saved=false;
            }
            if (ticks == 130) Screenshot.grab(client.gameDirectory,"VanillaMaster-java-ui.png",client.gameRenderer.mainRenderTarget(),1, ignored -> saved=true);
            if (ticks == 160) { JavaOverlay.close(); VanillaHooks.openModules(); saved=false; }
            if (ticks == 190) Screenshot.grab(client.gameDirectory,"VanillaMaster-modules.png",client.gameRenderer.mainRenderTarget(),1, ignored -> saved=true);
            if (ticks > 210 && saved) finish(client,"PASS: real vanilla title screen, native modules ready, Java voice settings/custom UI/module list rendered");
        } catch (Throwable failure) { failure.printStackTrace(); finish(client,"FAIL: " + failure); }
    }
    private static void finish(Minecraft client,String result) {
        finished=true;
        System.out.println("VANILLA_RUNTIME_QA " + result);
        try { Files.writeString(client.gameDirectory.toPath().resolve("qa-result.txt"),result); }
        catch (Exception failure) { failure.printStackTrace(); }
        client.stop();
    }
}
