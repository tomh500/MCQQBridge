package top.luotiany1.mcqq.crossplay;

import com.sun.tools.attach.VirtualMachine;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class AttachProbe {
    public static void main(String[] args) throws Exception {
        boolean javaAgent = args.length == 3 && args[2].equals("java");
        var java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        var child = new ProcessBuilder(java.toString(), "-Xverify:all", "-Xcheck:jni", "-cp", System.getProperty("java.class.path"),
                AttachFixture.class.getName(), args[0]).redirectErrorStream(true).start();
        try (var tasks = Executors.newVirtualThreadPerTaskExecutor();
                var input = new BufferedReader(new InputStreamReader(child.getInputStream()))) {
            tasks.submit(() -> {
                for (String line; (line = input.readLine()) != null;) {
                    System.out.println(line);
                    if (line.equals("FIXTURE_READY")) return true;
                }
                throw new AssertionError("Fixture exited before ready");
            }).get(20, TimeUnit.SECONDS);
            if (!javaAgent) {
            Path helper = Path.of(args[1]).toAbsolutePath().getParent().resolve("VanillaAttach.jar");
            var rejected = new ProcessBuilder(java.toString(), "--add-modules", "jdk.attach", "-cp", helper.toString(),
                    "top.luotiany1.mcqq.vanilla.AttachMain", "attach", Long.toString(child.pid()), "0")
                    .redirectErrorStream(true).start();
            if (!rejected.waitFor(10, TimeUnit.SECONDS)) {
                rejected.destroyForcibly();
                throw new AssertionError("Helper rejection timed out");
            }
            String reason = new String(rejected.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (rejected.exitValue() != 1 || !reason.contains("ERROR\tSecurityException"))
                throw new AssertionError("Helper accepted a non-game JVM");
            }
            // Only this probe's own child PID is attached; no external target PID is accepted.
            var vm = VirtualMachine.attach(Long.toString(child.pid()));
            try {
                if (javaAgent) vm.loadAgent(Path.of(args[1]).toAbsolutePath().toString(), "java");
                else vm.loadAgentPath(Path.of(args[1]).toAbsolutePath().toString(), "voice=0");
            }
            finally { vm.detach(); }
            child.getOutputStream().write('G');
            child.getOutputStream().flush();
            tasks.submit(() -> {
                for (String line; (line = input.readLine()) != null;) System.out.println(line);
                return true;
            }).get(20, TimeUnit.SECONDS);
            if (!child.waitFor(5, TimeUnit.SECONDS) || child.exitValue() != 0) throw new AssertionError("Hot attach fixture failed");
            System.out.println("PASS runtime attach to owned fixture with six already-loaded client classes");
        } finally { if (child.isAlive()) child.destroyForcibly(); }
    }
}
