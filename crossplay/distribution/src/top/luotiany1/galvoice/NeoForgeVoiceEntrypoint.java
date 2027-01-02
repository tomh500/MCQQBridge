package top.luotiany1.galvoice;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import top.luotiany1.mcqq.launcher.PlatformBridge;

@Mod(value = "galvoice", dist = Dist.CLIENT)
public final class NeoForgeVoiceEntrypoint {
    public NeoForgeVoiceEntrypoint(IEventBus bus) {
        PlatformBridge.create("top.luotiany1.galvoice.platform.neoforge.NeoForgeVoice",
                new Class<?>[] {IEventBus.class}, bus);
    }
}
