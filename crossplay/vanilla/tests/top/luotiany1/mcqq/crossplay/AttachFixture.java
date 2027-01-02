package top.luotiany1.mcqq.crossplay;

/** Loads the real client classes without starting a game, renderer, audio device or server. */
public final class AttachFixture {
    public static void main(String[] args) throws Exception {
        for (String name : new String[] {"net.minecraft.client.Minecraft",
                "net.minecraft.client.gui.components.ChatComponent", "net.minecraft.client.gui.screens.ChatScreen",
                "net.minecraft.client.gui.components.events.ContainerEventHandler",
                "net.minecraft.network.protocol.common.custom.DiscardedPayload",
                "net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl",
                "net.minecraft.client.multiplayer.ClientPacketListener", "net.minecraft.client.gui.Hud",
                "net.minecraft.client.resources.language.ClientLanguage"}) {
            Class.forName(name, false, ClassLoader.getSystemClassLoader()).getDeclaredMethods();
        }
        System.out.println("FIXTURE_READY");
        System.out.flush();
        if (System.in.read() != 'G') throw new AssertionError("Missing test continuation");
        if (!Boolean.getBoolean("vanillamaster.native.ready")) throw new AssertionError("Native attach was not acknowledged");
        VanillaProbe.main(args);
    }
}
