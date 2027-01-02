package top.luotiany1.mcqq.qa;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

public final class ConnectProbe {
    private ConnectProbe() {}
    public static void start(Minecraft client) throws Exception {
        String server = System.getProperty("crossplay.qa.server");
        if (!"127.0.0.1:25565".equals(server)) throw new IllegalArgumentException("Use the existing development server");
        WorldQuery.arm(client, client::execute, client::stop, "top.luotiany1.mcqq.crossplay.NeoForgeMaster");
        ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(server),
                new ServerData("Crossplay QA", server, ServerData.Type.OTHER), false, null);
    }
}
