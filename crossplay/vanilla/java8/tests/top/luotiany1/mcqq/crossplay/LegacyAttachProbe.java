package top.luotiany1.mcqq.crossplay;

import com.sun.tools.attach.VirtualMachine;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.*;

public final class LegacyAttachProbe {
    public static void main(String[] args) throws Exception {
        Path java = Paths.get(System.getProperty("java.home"), "..", "bin", "java.exe").normalize();
        if (!Files.isRegularFile(java)) java = Paths.get(System.getProperty("java.home"), "bin", "java.exe");
        Process child = new ProcessBuilder(java.toString(), "-Xverify:all", "-cp", System.getProperty("java.class.path"),
                LegacyAttachFixture.class.getName(), args[0], args[1]).redirectErrorStream(true).start();
        ExecutorService tasks = Executors.newSingleThreadExecutor();
        try (BufferedReader input = new BufferedReader(new InputStreamReader(child.getInputStream()))) {
            String pid = tasks.submit(() -> {
                for (String line; (line = input.readLine()) != null;) {
                    if (line.startsWith("FIXTURE_READY\t")) return line.substring("FIXTURE_READY\t".length());
                    System.out.println(line);
                } throw new AssertionError("Fixture exited");
            }).get(20, TimeUnit.SECONDS);
            VirtualMachine vm = VirtualMachine.attach(pid);
            try { vm.loadAgent(Paths.get(args[1]).toAbsolutePath().toString(), "java"); }
            catch (Exception failure) {
                child.destroy(); child.waitFor(5, TimeUnit.SECONDS);
                for (String line; (line = input.readLine()) != null;) System.out.println(line);
                throw failure;
            }
            finally { vm.detach(); }
            child.getOutputStream().write('G'); child.getOutputStream().flush();
            tasks.submit(() -> { for (String line; (line = input.readLine()) != null;) System.out.println(line); return true; }).get(20, TimeUnit.SECONDS);
            if (!child.waitFor(5, TimeUnit.SECONDS) || child.exitValue() != 0) throw new AssertionError("Attach child failed");
            System.out.println("PASS Java8 explicit Attach to own fixture, three already-loaded vanilla classes retransformed");
        } finally { if (child.isAlive()) child.destroyForcibly(); tasks.shutdownNow(); }
    }
}
