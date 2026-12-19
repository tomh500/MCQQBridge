package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Paths;
import net.minecraft.server.packs.metadata.pack.PackFormat;
import net.minecraft.server.packs.PackType;
import net.minecraft.util.InclusiveRange;

/** Use the actual 26.x client pack codec without starting the game. */
public final class PackMetadataTest {
    public static void main(String[] args) throws Exception {
        try (Reader input = Files.newBufferedReader(Paths.get(args[0]))) {
            JsonObject pack = JsonParser.parseReader(input).getAsJsonObject().getAsJsonObject("pack");
            InclusiveRange<PackFormat> formats = PackFormat.packCodec(PackType.CLIENT_RESOURCES).codec()
                    .parse(JsonOps.INSTANCE, pack).getOrThrow();
            for (PackFormat version : new PackFormat[]{new PackFormat(1, 0), new PackFormat(3, 0),
                    new PackFormat(6, 0), new PackFormat(97, 1), new PackFormat(104, 0)}) {
                if (!formats.isValueInRange(version)) throw new AssertionError(version);
            }
        }
    }
}
