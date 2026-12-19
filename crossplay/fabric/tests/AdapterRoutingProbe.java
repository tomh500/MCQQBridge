package top.luotiany1.mcqq.crossplay;

import java.util.List;
import java.util.Properties;

/** Run against the packaged universal JAR and Fabric Loader, without launching Minecraft. */
public final class AdapterRoutingProbe {
    public static void main(String[] args) throws Exception {
        Properties index = new Properties();
        try (var input = FabricMaster.class.getResourceAsStream("/mastergal-clients.properties")) {
            index.load(input);
        }
        String latest = index.getProperty(index.getProperty("latest"));
        for (String version : List.of("26.4.2", "26.5", "27.1")) {
            if (!latest.equals(FabricMaster.selectAdapter(index, version))) throw new AssertionError(version);
        }
        for (String version : List.of("1.20", "26.2", "26.3", "26.4-rc.1", "26.4", "26.4.1")) {
            if (!index.getProperty(version).equals(FabricMaster.selectAdapter(index, version))) {
                throw new AssertionError(version);
            }
        }
        for (String version : List.of("1.19", "26.1.9", "unknown")) {
            if (FabricMaster.selectAdapter(index, version) != null) throw new AssertionError(version);
        }
        System.out.println("Fabric routing OK, 27.1 -> " + latest);
    }
}
