package top.luotiany1.mcqq.crossplay;

/** Reports only modules whose local entrypoint has actually completed installation. Java 8 compatible. */
public final class VanillaModules {
    private static String installed = "[]";
    private static final java.util.Map<String, String> modules = new java.util.LinkedHashMap<String, String>();
    private VanillaModules() {}
    static synchronized void agentInstalled(String kind, String version) {
        if (!kind.matches("[a-z0-9-]+") || !version.matches("[a-zA-Z0-9._-]+")) throw new IllegalArgumentException();
        installed("vanillamaster", version, kind);
    }
    static synchronized void installed(String id, String version, String kind) {
        if (!id.matches("[a-z0-9-]+") || !version.matches("[a-zA-Z0-9._-]+") || !kind.matches("[a-z0-9-]+"))
            throw new IllegalArgumentException();
        modules.put(id, "{\"id\":\"" + id + "\",\"version\":\"" + version + "\",\"kind\":\"" + kind + "\"}");
        refresh();
    }
    static synchronized void uninstalled(String id) { modules.remove(id); refresh(); }
    private static void refresh() {
        installed = "[" + String.join(",", modules.values()) + "]";
        System.setProperty("vanillamaster.modules", installed);
    }
    public static synchronized String json() { return installed; }
}
