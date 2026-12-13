package top.luotiany1.mcqq.crossplay;

import java.util.function.Consumer;
import net.minecraft.client.Minecraft;

interface ForgeClient {
    GalApi<Minecraft> api();
    GalEventApi<Minecraft> events();
    void onSessionClosed(Consumer<Minecraft> listener);
    void start();
}
