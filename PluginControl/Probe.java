package top.luotiany1.plugincontrol;

import java.io.File;
import java.util.*;

public final class Probe extends Control<String, String> {
    private String active;
    private final File jar;
    private int stops;
    Probe(File file) { super(file.getParentFile()); jar = file; }
    String find(String name) { return name.equals("PluginControl") ? name : active; }
    String name(String plugin) { return plugin; }
    File source(String plugin) { return jar; }
    String inspect(File file, String old) throws Exception {
        require(Objects.equals(old, active), "Duplicate");
        verify(file, "Test", "top.luotiany1.plugincontrol.Control");
        return "Test";
    }
    void unload(String plugin) { stops++; active = null; }
    String load(File file, String d) { return active = d; }
    void reject(String... args) throws Exception {
        try { execute(args); throw new AssertionError(Arrays.toString(args)); }
        catch (IllegalStateException | IllegalArgumentException expected) {}
    }
    public static void main(String[] args) throws Exception {
        Probe p = new Probe(new File(args[0]).getCanonicalFile());
        String file = p.jar.getName();
        p.reject("unload", "PluginControl");
        p.reject("load", "../" + file);
        p.reject("load", ".." + (char)92 + file);
        p.reject("load", "C:" + file);
        p.reject("reload", "Test");
        p.execute("load", file);
        p.reject("load", file);
        p.reject("reload", "Test", "missing.jar");
        require(p.stops == 0 && "Test".equals(p.active), "Preflight unloaded active plugin");
        p.execute("reload", "Test");
        p.execute("unload", "Test");
        require(p.stops == 2 && p.active == null, "Wrong lifecycle");
        Class<?> main = Class.forName("top.luotiany1.plugincontrol." + args[1], false, Probe.class.getClassLoader());
        main.getDeclaredMethods();
        for (Class<?> nested : main.getDeclaredClasses()) nested.getDeclaredMethods();
        Class<?> manager = Class.forName(args[2], false, Probe.class.getClassLoader());
        for (int i = 3; i < args.length; i++) manager.getDeclaredField(args[i]);
        System.out.println("OK " + args[0] + " " + manager.getProtectionDomain().getCodeSource());
    }
}
