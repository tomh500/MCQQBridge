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
        byte[] childMeta = null;
        byte[] otherMeta = null;
        byte[] index;
        try (var jar = new ZipFile(masterPath.toFile())) {
            masterMeta = jar.getInputStream(jar.getEntry("fabric.mod.json")).readAllBytes();
            index = jar.getInputStream(jar.getEntry("mastergal-clients.properties")).readAllBytes();
            try (var input = new ZipInputStream(jar.getInputStream(jar.getEntry("META-INF/jars/mastergal-client-sdk-fabric-26.2.jar")))) {
                for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                    if (entry.getName().equals("fabric.mod.json")) otherMeta = input.readAllBytes();
                }
            }
            var nested = jar.getEntry("META-INF/jars/mastergal-client-sdk-fabric-26.3.jar");
            try (var input = new ZipInputStream(jar.getInputStream(nested))) {
                for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                    if (entry.getName().equals("fabric.mod.json")) {
                        childMeta = input.readAllBytes();
                        break;
                    }
                }
            }
        }
        if (childMeta == null) throw new AssertionError("Missing content metadata");
        var versions = new java.util.Properties();
        versions.load(new ByteArrayInputStream(index));
        for (String version : versions.stringPropertyNames()) {
            var child = nested("META-INF/jars/mastergal-client-sdk-fabric-26.3.jar", 0,
                    parse(childMeta, "nested.jar"), false, new ArrayList<>());
            var other = nested("META-INF/jars/mastergal-client-sdk-fabric-26.2.jar", 1,
                    parse(otherMeta, "other.jar"), false, new ArrayList<>());
            var root = plain(List.of(masterPath), parse(masterMeta, masterPath.toString()), false, new ArrayList<>(List.of(child, other)));
            call("addParent", new Class<?>[]{ModCandidateImpl.class}, child, root);
            call("addParent", new Class<?>[]{ModCandidateImpl.class}, other, root);
            var candidates = new ArrayList<>(List.of(root, child, other, stub("minecraft", version),
                    stub("java", "25"), stub("fabricloader", "0.20.1"), stub("fabric-api", "1.0.0"),
                    stub("fabric-networking-api-v1", "7.0.0"), stub("fabric-command-api-v2", "3.2.0"),
                    stub("fabric-lifecycle-events-v1", "5.0.0")));
            var resolved = ModResolver.resolve(candidates, EnvType.CLIENT, new java.util.HashMap<>());
            boolean active = resolved.stream().anyMatch(mod -> mod.getId().equals("mastergal_clientsdk_fabric"));
            boolean older = resolved.stream().anyMatch(mod -> mod.getId().equals("mastergal_clientsdk_fabric_262"));
            if (older != version.equals("26.2") || active != version.equals("26.3")) throw new AssertionError("Incorrect nested mod activation for " + version);
        }
        System.out.println("PASS Fabric Loader resolves all " + versions.size() + " aliases; bundled content loads only on compatible 26.2/26.3");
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
