package top.luotiany1.mcqq.crossplay;

import java.util.function.Consumer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import top.luotiany1.mcqq.launcher.PlatformBridge;

@Mod(value = "neoforgemaster", dist = Dist.CLIENT)
public final class NeoForgeMaster {
    private static String implementation = "top.luotiany1.mcqq.platform.neoforge.crossplay.NeoForgeMaster";
    public NeoForgeMaster(IEventBus bus) {
        try {
            Object version=Class.forName("net.minecraft.SharedConstants").getMethod("getCurrentVersion").invoke(null);
            String id;
            try { id=String.valueOf(version.getClass().getMethod("id").invoke(version)); }
            catch(NoSuchMethodException legacy) { id=String.valueOf(version.getClass().getMethod("getId").invoke(version)); }
            if(id.equals("1.21.11")) implementation="top.luotiany1.mcqq.crossplay.neocompat.NeoForgeBasicBridge";
        } catch(ReflectiveOperationException failure) { throw new IllegalStateException("Cannot identify NeoForge Minecraft version",failure); }
        PlatformBridge.create(implementation, new Class<?>[] {IEventBus.class}, bus);
    }
    @SuppressWarnings("unchecked")
    public static <T> GalApi<T> api() {
        return (GalApi<T>) PlatformBridge.call(implementation, "api", new Class<?>[0]);
    }
    @SuppressWarnings("unchecked")
    public static <T> GalEventApi<T> events() {
        return (GalEventApi<T>) PlatformBridge.call(implementation, "events", new Class<?>[0]);
    }
    public static <T> void onSessionClosed(Consumer<T> listener) {
        PlatformBridge.call(implementation, "onSessionClosed", new Class<?>[] {Consumer.class}, listener);
    }
}
