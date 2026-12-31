package top.luotiany1.mcqq.crossplay;

import com.sun.tools.attach.VirtualMachine;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class AttachProbe {
    public static void main(String[] args) throws Exception {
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
            // Only this probe's own child PID is attached; no external target PID is accepted.
            var vm = VirtualMachine.attach(Long.toString(child.pid()));
            try { vm.loadAgentPath(Path.of(args[1]).toAbsolutePath().toString(), "voice=0"); }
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
