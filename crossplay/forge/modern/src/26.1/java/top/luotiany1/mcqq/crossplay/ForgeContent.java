package top.luotiany1.mcqq.crossplay;

/** Only for compiling the transport against the 26.1 API. Never included in the universal JAR. */
final class ForgeContent {
    static void install(ForgeClient client) { throw new UnsupportedOperationException("Requires MC 26.2+"); }
}

final class ForgeNative {
    static void install(GalEndpoint<net.minecraft.client.Minecraft> gal) { throw new UnsupportedOperationException("Requires MC 26.2+"); }
}
