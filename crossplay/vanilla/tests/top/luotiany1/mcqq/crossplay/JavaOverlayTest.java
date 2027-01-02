package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/** Pure model and launch-command tests; no game or native library is started. */
public final class JavaOverlayTest {
    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    public static void main(String[] args) throws Exception {
        var model = JavaOverlay.parse(bytes("{\"id\":\"demo\",\"interactive\":false,\"items\":[{\"type\":\"progress\",\"text\":\"氧气\",\"value\":4,\"maximum\":10}]}"));
        if (model.interactive() || !model.items().getFirst().text().equals("氧气")) throw new AssertionError("Model changed");
        if (JavaOverlay.fit(model, 320, 240) != 0.5f) throw new AssertionError("GUI scaling changed");
        Class<?> panel = Class.forName(JavaOverlay.class.getName() + "$Panel", false, JavaOverlay.class.getClassLoader());
        var render = java.util.Arrays.stream(net.minecraft.client.gui.screens.Screen.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("extractRenderState")).findFirst().orElseThrow();
        panel.getDeclaredMethod(render.getName(), render.getParameterTypes());
        for (String invalid : List.of("{}", "{\"id\":\"x\",\"width\":-1}",
                "{\"id\":\"x\",\"items\":[{\"type\":\"exec\"}]}",
                "{\"id\":\"x\",\"items\":[{\"maximum\":\"NaN\"}]}")) {
            try { JavaOverlay.parse(bytes(invalid)); throw new AssertionError("Invalid UI accepted"); }
            catch (IllegalArgumentException expected) { }
        }
        Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        Path agent = Path.of(args[0]);
        var command = VanillaLauncher.command(java, agent, "C:/path with spaces/client.jar", List.of("--username", "test name"));
        if (!command.get(1).equals("-javaagent:" + agent.toAbsolutePath() + "=java")
                || !command.getLast().equals("test name") || command.size() != 7) throw new AssertionError("Launch argument boundary changed");
        var guiArgs = VanillaLauncherWindow.arguments("--gameDir\r\nC:/path with spaces\r\n\r\n--username\nplayer");
        if (!guiArgs.equals(List.of("--gameDir", "C:/path with spaces", "--username", "player"))) throw new AssertionError("GUI argument boundary changed");
        if (!VanillaAttach.vanillaMain("net.minecraft.client.main.Main --accessToken secret")
                || VanillaAttach.vanillaMain("other.Main net.minecraft.client.main.Main")) throw new AssertionError("Client selector changed");
        if (!VanillaHooks.modernVersion("26.3") || !VanillaHooks.modernVersion("27.1")
                || VanillaHooks.modernVersion("1.12.2")) throw new AssertionError("Version gate changed");
        System.out.println("PASS Java UI model limits, progress/text, unsupported controls, launch arguments, future adapter gate");
    }
}
