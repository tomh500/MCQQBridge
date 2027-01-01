import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** Uses the actual game's metadata codec, without starting a client or server. */
public final class VerifyPackMetadata {
    public static void main(String[] args) throws Exception {
        Class.forName("net.minecraft.SharedConstants").getMethod("tryDetectVersion").invoke(null);
        Class.forName("net.minecraft.server.Bootstrap").getMethod("bootStrap").invoke(null);
        Class<?> metadata = Class.forName("net.minecraft.server.packs.resources.ResourceMetadata");
        Class<?> type = Class.forName("net.minecraft.server.packs.metadata.MetadataSectionType");
        Object clientType = Class.forName("net.minecraft.server.packs.metadata.pack.PackMetadataSection")
                .getField("CLIENT_TYPE").get(null);
        try (var input = Files.newInputStream(Path.of(args[0]))) {
            Object parsed = metadata.getMethod("fromJsonStream", java.io.InputStream.class).invoke(null, input);
            Optional<?> section = (Optional<?>) metadata.getMethod("getSection", type).invoke(parsed, clientType);
            if (section.isEmpty()) throw new AssertionError("Missing client pack metadata");
            System.out.println("PASS: " + section.get());
        }
    }
}
