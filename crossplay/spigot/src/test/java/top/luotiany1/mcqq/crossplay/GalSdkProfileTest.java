package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;

public final class GalSdkProfileTest {
    public static void main(String[] args) {
        for (String loader : new String[] {"fabric", "forge", "neoforge", "vanilla"}) {
            GalSdk.Client profile = GalSdk.parse((loader + "|26.4.1|0.4.1|").getBytes(StandardCharsets.US_ASCII),
                    EnumSet.noneOf(GalSdk.Capability.class));
            if (!loader.equals(profile.loader) || !profile.capabilities.isEmpty()) throw new AssertionError();
        }
        GalSdk.Client profile = GalSdk.parse("vanilla|26.4.1|0.4.1|MENU,JEI,BROWSER".getBytes(StandardCharsets.US_ASCII),
                EnumSet.noneOf(GalSdk.Capability.class));
        if (!profile.capabilities.isEmpty()) throw new AssertionError("Profile granted unnegotiated capabilities");
        try {
            GalSdk.parse("unknown|26.4.1|0.4.1|".getBytes(StandardCharsets.US_ASCII),
                    EnumSet.noneOf(GalSdk.Capability.class));
            throw new AssertionError("Unknown loader accepted");
        } catch (IllegalArgumentException expected) { }
        System.out.println("PASS four client profiles and negotiated capabilities");
    }
}
