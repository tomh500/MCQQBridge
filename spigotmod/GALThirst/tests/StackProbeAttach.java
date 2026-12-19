import com.sun.tools.attach.VirtualMachine;
import java.lang.instrument.Instrumentation;
import java.net.URLClassLoader;
import java.nio.file.Path;

public final class StackProbeAttach {
    public static void main(String[] args) throws Exception {
        VirtualMachine vm = VirtualMachine.attach(args[0]);
        try { vm.loadAgent(args[1], args[2]); } finally { vm.detach(); }
    }
    public static void agentmain(String report, Instrumentation instrumentation) throws Exception {
        for (Class<?> type : instrumentation.getAllLoadedClasses()) {
            if (type.getName().equals("org.bukkit.Bukkit")) {
                var url = StackProbeAttach.class.getProtectionDomain().getCodeSource().getLocation();
                var loader = new URLClassLoader(new java.net.URL[]{url}, type.getClassLoader()) {
                    @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                        if (!name.equals("StackProbe")) return super.loadClass(name, resolve);
                        Class<?> found = findLoadedClass(name);
                        if (found == null) found = findClass(name);
                        if (resolve) resolveClass(found);
                        return found;
                    }
                };
                Class.forName("StackProbe", true, loader).getMethod("run", String.class).invoke(null, report);
                return;
            }
        }
        throw new IllegalStateException("Attach only to the existing development server");
    }
}
