package top.luotiany1.mcqq.crossplay.fabriccompat;

import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import top.luotiany1.mcqq.crossplay.GalApi;

final class BasicProfile {
    private BasicProfile() {}
    static <P> void install(GalApi<P> api, Supplier<String> minecraft, Supplier<String> loader,
            BiConsumer<P, String> notice) {
        api.onRequest("mastergal:client_info", (peer, bytes) -> bytes.length == 0
                ? minecraft.get().getBytes(StandardCharsets.UTF_8) : null);
        api.onRequest("mastergal:sdk_profile_v1", (peer, bytes) -> bytes.length == 0
                ? ("fabric|" + minecraft.get() + "|" + loader.get() + "|compatibility")
                    .getBytes(StandardCharsets.US_ASCII) : null);
        api.onEvent("mastergal:notice", (peer, bytes) ->
                notice.accept(peer, "MasterGAL: " + new String(bytes, StandardCharsets.UTF_8)));
    }
}
