package top.luotiany1.mcqq.crossplay;

import com.google.gson.*;
import io.netty.buffer.*;
import java.io.*;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.jar.*;
import top.luotiany1.mcqq.vanilla.internal.asm.*;

/** Loads/verifies real 1.12.2 classes without initializing Minecraft, a renderer or a server. */
public final class LegacyProbe {
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        check("java8".equals(System.getProperty("vanillamaster.agent")), "Wrong agent");
        check("loading".equals(System.getProperty("vanillamaster.status")), "Reported ready before game initialization");
        check(VanillaModules.json().contains("java8-agent") && !VanillaModules.json().contains("rawinput"), "Module list fabricated");
        try (JarFile game = new JarFile(args[0])) {
            for (String name : Arrays.asList("bib", "brz", "biq", "bjb", "bkn")) {
                byte[] original; try (InputStream input = game.getInputStream(game.getJarEntry(name + ".class"))) { original = read(input); }
                byte[] patched = LegacyTransformer.transform(name, original);
                check(!Arrays.equals(original, patched), "Missing hook " + name);
                Class.forName(name, false, ClassLoader.getSystemClassLoader()).getDeclaredMethods();
            }
            check(LegacyTransformer.transform("other/Class", new byte[0]) == null, "Unrelated class changed");
            try { LegacyTransformer.transform("bib", resource("LegacyDeclaration.class")); throw new AssertionError("Accepted wrong layout"); }
            catch (IllegalStateException expected) { }
            linkage(args[1], game);
        }
        packets(); bridge(); display();
        LegacyOverlay.Model model = LegacyOverlay.parse(bytes("{\"id\":\"x\",\"items\":[{\"type\":\"progress\",\"value\":4,\"maximum\":10}]}"));
        check(LegacyOverlay.fit(model, 320, 240) == .5f, "Scaling mismatch");
        for (String invalid : Arrays.asList("{}", "{\"id\":\"x\",\"items\":[{\"type\":\"exec\"}]}", "{\"id\":\"x\",\"width\":-1}")) {
            try { LegacyOverlay.parse(bytes(invalid)); throw new AssertionError("Invalid UI accepted"); }
            catch (RuntimeException expected) { }
        }
        System.out.println("PASS Java8 real vanilla hooks/linkage, packet buffer ownership/limits/fallback, event/RPC/modules/reset, consent/UI/scaling, no premature ready");
    }
    private static void packets() throws Exception {
        Class<?> buffer = Class.forName("gy"), packet = Class.forName("iw");
        Constructor<?> constructor = packet.getConstructor(String.class, buffer);
        Method copy = LegacyHooks.class.getDeclaredMethod("copyPayload", packet); copy.setAccessible(true);
        ByteBuf contents = Unpooled.wrappedBuffer(GalPacket.reset());
        Object incoming = constructor.newInstance(GalPacket.CLIENT_CHANNEL, buffer.getConstructor(ByteBuf.class).newInstance(contents));
        check(Arrays.equals((byte[])copy.invoke(null, incoming), GalPacket.reset()) && contents.refCnt() == 0, "Buffer ownership mismatch");
        contents = Unpooled.buffer(GalPacket.MAX_FRAME + 1).writeZero(GalPacket.MAX_FRAME + 1);
        incoming = constructor.newInstance(GalPacket.CLIENT_CHANNEL, buffer.getConstructor(ByteBuf.class).newInstance(contents));
        check(copy.invoke(null, incoming) == null && contents.refCnt() == 0, "Oversize payload accepted/leaked");
        contents = Unpooled.wrappedBuffer(new byte[] {1});
        incoming = constructor.newInstance("other:channel", buffer.getConstructor(ByteBuf.class).newInstance(contents));
        check(!LegacyHooks.receive(null, incoming) && contents.refCnt() == 1, "Vanilla fallback consumed"); contents.release();
    }
    private static void bridge() {
        @SuppressWarnings("unchecked") GalEndpoint<String>[] pair = new GalEndpoint[2];
        pair[0] = new GalEndpoint<>(true, (p, b) -> pair[1].receive(p, b), e -> { throw e; });
        pair[1] = new GalEndpoint<>(false, (p, b) -> pair[0].receive(p, b), e -> { throw e; });
        LegacyHooks.registerProtocol(pair[0]);
        GalEventApi<String> client = new GalEventApi<>(pair[0]), server = new GalEventApi<>(pair[1]);
        AtomicInteger calls = new AtomicInteger();
        client.listenForEvent("demo", "game", "Event", (p, data) -> { check("Steve".equals(data.get("name")), "Event changed"); calls.incrementAndGet(); });
        server.listenForFunction("demo", "game", "Query", (p, data) -> data);
        pair[0].begin("peer");
        check(server.notifyPeer("peer", "demo", "game", "Event", Collections.<String, Object>singletonMap("name", "Steve")) && calls.get() == 1, "Event failed");
        check(client.callFunction("peer", "demo", "game", "Query", Collections.<String, Object>singletonMap("value", 4)).join().containsKey("value"), "RPC failed");
        check(new String(pair[1].request("peer", "mastergal:client_info", new byte[0]).join(), StandardCharsets.UTF_8).equals("1.12.2"), "Version changed");
        check(new String(pair[1].request("peer", "mastergal:modules_v1", new byte[0]).join(), StandardCharsets.US_ASCII).equals(VanillaModules.json()), "Modules mismatch");
        pair[0].receive("peer", GalPacket.reset()); check(!pair[0].isReady("peer"), "Reset ignored"); pair[0].begin("peer"); check(pair[0].isReady("peer"), "Reconnect failed");
    }
    private static void display() throws Exception {
        Queue<Runnable> wire = new ArrayDeque<>();
        @SuppressWarnings("unchecked") GalEndpoint<String>[] pair = new GalEndpoint[2];
        pair[0] = new GalEndpoint<>(true, (p, b) -> wire.add(() -> pair[1].receive(p, b)), e -> { throw e; });
        pair[1] = new GalEndpoint<>(false, (p, b) -> wire.add(() -> pair[0].receive(p, b)), e -> { throw e; });
        AtomicReference<JsonObject> model = new AtomicReference<>();
        VanillaDisplay<String> display = new VanillaDisplay<>(pair[0], b -> model.set(new JsonParser().parse(new String(b, StandardCharsets.UTF_8)).getAsJsonObject()));
        Map<String, byte[]> declarations = new LinkedHashMap<>(); declarations.put("status", resource("LegacyDeclaration.class"));
        GalDisplayBatch batch = new GalDisplayBatch("demo", declarations); AtomicInteger accepts = new AtomicInteger();
        pair[1].onReady(p -> pair[1].sendEvent(p, GalDisplayBatch.OFFER, batch.offer().getBytes(StandardCharsets.US_ASCII)));
        pair[1].onRequest(GalDisplayBatch.FETCH, (p, b) -> batch.part(Integer.parseInt(new String(b, StandardCharsets.US_ASCII).substring(65))));
        pair[1].onEvent(GalDisplayBatch.ACCEPT, (p, b) -> { accepts.incrementAndGet(); pair[1].sendEvent(p, GalProgram.STATE, (batch.programs.get(0).digest + "|4").getBytes(StandardCharsets.US_ASCII)); });
        Path directory = Files.createTempDirectory("vanilla-java8-display-"); Path decisions = directory.resolve("display.properties");
        try {
            display.begin("peer", "localhost:25565", decisions); pair[0].begin("peer"); drain(wire); display.tick();
            String first = model.get().get("id").getAsString();
            check(display.reply(bytes("{\"id\":\"" + first + "\",\"control\":\"remember\"}")), "Consent reply ignored"); drain(wire); display.tick();
            check(accepts.get() == 1 && Files.isRegularFile(decisions) && model.get().toString().contains("oxygen"), "Display consent/state failed");
            display.reset(); check(display.reply(bytes("{\"id\":\"" + first + "\",\"control\":\"once\"}")) && accepts.get() == 1, "Stale consent accepted");
        } finally { Files.deleteIfExists(decisions); Files.deleteIfExists(directory); }
    }
    private static void linkage(String jar, JarFile game) throws Exception {
        try (JarFile own = new JarFile(jar)) {
            Enumeration<JarEntry> entries = own.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.getName().startsWith("top/luotiany1/mcqq/crossplay/") || !entry.getName().endsWith(".class")) continue;
                try (InputStream input = own.getInputStream(entry)) {
                    new ClassReader(input).accept(new ClassVisitor(Opcodes.ASM9) {
                        @Override public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                            return new MethodVisitor(Opcodes.ASM9) {
                                @Override public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean itf) {
                                    if (game.getJarEntry(owner + ".class") == null) return;
                                    try { check(method(Class.forName(owner.replace('/', '.'), false, ClassLoader.getSystemClassLoader()), name, descriptor), "Missing vanilla method " + owner + "." + name + descriptor); }
                                    catch (ClassNotFoundException failure) { throw new AssertionError(failure); }
                                }
                                @Override public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                                    if (game.getJarEntry(owner + ".class") == null) return;
                                    try { check(field(Class.forName(owner.replace('/', '.'), false, ClassLoader.getSystemClassLoader()), name, descriptor), "Missing vanilla field " + owner + "." + name + descriptor); }
                                    catch (ClassNotFoundException failure) { throw new AssertionError(failure); }
                                }
                            };
                        }
                    }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                }
            }
        }
        Class<?> panel = Class.forName(LegacyOverlay.class.getName() + "$Panel", false, ClassLoader.getSystemClassLoader());
        panel.getDeclaredMethod("a", int.class, int.class, float.class); panel.getDeclaredMethod("b"); panel.getDeclaredMethod("d");
    }
    private static boolean method(Class<?> type, String name, String descriptor) {
        if (name.equals("<init>")) { for (Constructor<?> member : type.getDeclaredConstructors()) if (Type.getConstructorDescriptor(member).equals(descriptor)) return true; return false; }
        for (Method member : type.getDeclaredMethods()) if (member.getName().equals(name) && Type.getMethodDescriptor(member).equals(descriptor)) return true;
        if (type.getSuperclass() != null && method(type.getSuperclass(), name, descriptor)) return true;
        for (Class<?> parent : type.getInterfaces()) if (method(parent, name, descriptor)) return true; return false;
    }
    private static boolean field(Class<?> type, String name, String descriptor) {
        for (Field member : type.getDeclaredFields()) if (member.getName().equals(name) && Type.getDescriptor(member.getType()).equals(descriptor)) return true;
        return type.getSuperclass() != null && field(type.getSuperclass(), name, descriptor);
    }
    private static byte[] resource(String name) throws IOException { try (InputStream input = LegacyProbe.class.getResourceAsStream(name)) { return read(input); } }
    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    private static byte[] read(InputStream input) throws IOException { ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buffer = new byte[8192]; for (int n; (n = input.read(buffer)) >= 0;) out.write(buffer, 0, n); return out.toByteArray(); }
    private static void drain(Queue<Runnable> wire) { while (!wire.isEmpty()) wire.remove().run(); }
}
final class LegacyDeclaration { public static String display() { return "MAX 10\nLE 10 00FFFF oxygen"; } }
