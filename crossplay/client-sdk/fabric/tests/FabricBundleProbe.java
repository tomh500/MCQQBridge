package probe;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.discovery.ModResolver;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.LoaderModMetadata;
import net.fabricmc.loader.impl.metadata.ModMetadataParser;
import net.fabricmc.loader.impl.metadata.VersionOverrides;

public final class FabricBundleProbe {
    public static void main(String[] args) throws Exception {
        Path masterPath = Path.of(args[0]);
        byte[] masterMeta;
        var metadata = new java.util.LinkedHashMap<String, byte[]>();
        byte[] index;
        try (var jar = new ZipFile(masterPath.toFile())) {
            masterMeta = jar.getInputStream(jar.getEntry("fabric.mod.json")).readAllBytes();
            index = jar.getInputStream(jar.getEntry("mastergal-clients.properties")).readAllBytes();
            for (String game : List.of("26.2", "26.3", "26.4")) {
                try (var input = new ZipInputStream(jar.getInputStream(jar.getEntry("META-INF/jars/mastergal-client-sdk-fabric-" + game + ".jar")))) {
                    for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                        if (entry.getName().equals("fabric.mod.json")) metadata.put(game, input.readAllBytes());
                    }
                }
            }
        }
        if (metadata.size() != 3) throw new AssertionError("Missing content metadata");
        var versions = new java.util.Properties();
        versions.load(new ByteArrayInputStream(index));
        if (!versions.containsKey("26.4") || versions.getProperty("26.4").equals(versions.getProperty("26.4-rc-1")))
            throw new AssertionError("26.4 must select its release adapter");
        for (String version : versions.stringPropertyNames()) {
            var children = new ArrayList<ModCandidateImpl>();
            for (var item : metadata.entrySet()) children.add(nested("META-INF/jars/mastergal-client-sdk-fabric-" + item.getKey() + ".jar",
                    children.size(), parse(item.getValue(), item.getKey()), false, new ArrayList<>()));
            var root = plain(List.of(masterPath), parse(masterMeta, masterPath.toString()), false, children);
            for (var child : children) call("addParent", new Class<?>[]{ModCandidateImpl.class}, child, root);
            var candidates = new ArrayList<>(List.of(root, stub("minecraft", version),
                    stub("java", "25"), stub("fabricloader", "0.20.1"), stub("fabric-api", "1.0.0"),
                    stub("fabric-networking-api-v1", "7.0.0"), stub("fabric-command-api-v2", "3.2.0"),
                    stub("fabric-lifecycle-events-v1", "5.0.0")));
            candidates.addAll(children);
            var resolved = ModResolver.resolve(candidates, EnvType.CLIENT, new java.util.HashMap<>());
            for (var game : metadata.keySet()) {
                String id = "mastergal_clientsdk_fabric" + (game.equals("26.3") ? "" : "_" + game.replace(".", ""));
                boolean active = resolved.stream().anyMatch(mod -> mod.getId().equals(id));
                if (active != version.equals(game)) throw new AssertionError("Incorrect nested mod activation for " + version + ": " + id);
            }
        }
        System.out.println("PASS Fabric Loader resolves all " + versions.size() + " aliases; bundled content loads only on compatible 26.2/26.3/26.4");
    }

    private static ModCandidateImpl stub(String id, String version) throws Exception {
        var metadata = "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"" + version + "\"}";
        return plain(List.of(Path.of(id + ".jar")),
                parse(metadata.getBytes(StandardCharsets.UTF_8), id), false, new ArrayList<>());
    }

    private static ModCandidateImpl plain(List<Path> paths, LoaderModMetadata metadata, boolean remap, List<ModCandidateImpl> nested) throws Exception {
        return (ModCandidateImpl) call("createPlain", new Class<?>[]{List.class, LoaderModMetadata.class, boolean.class, java.util.Collection.class}, null, paths, metadata, remap, nested);
    }
    private static ModCandidateImpl nested(String path, long hash, LoaderModMetadata metadata, boolean remap, List<ModCandidateImpl> nested) throws Exception {
        return (ModCandidateImpl) call("createNested", new Class<?>[]{String.class, long.class, LoaderModMetadata.class, boolean.class, java.util.Collection.class}, null, path, hash, metadata, remap, nested);
    }
    private static Object call(String name, Class<?>[] types, Object target, Object... arguments) throws Exception {
        var method = ModCandidateImpl.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, arguments);
    }
    private static LoaderModMetadata parse(byte[] metadata, String path) throws Exception {
        return ModMetadataParser.parseMetadata(new ByteArrayInputStream(metadata), path, List.of(),
                new VersionOverrides(), new DependencyOverrides(Path.of(".")), false);
    }
}
