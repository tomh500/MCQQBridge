package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Optional local entrypoint for the existing SpigotMaster notice and guide demo. */
public final class VanillaExample {
    public static void initialize() {
        VanillaMaster.listenForEvent("mastergal:notice", bytes -> message(new String(bytes, StandardCharsets.UTF_8)));
        VanillaMaster.listenForEvent("galdemo", "server", "Status", data -> {
            if (Integer.valueOf(1).equals(data.get("version")))
                message("当前世界：" + data.get("worldName") + "，" +
                        (Boolean.TRUE.equals(data.get("checkedIn")) ? "已签到" : "未签到"));
        });
        VanillaMaster.listenForEvent("galdemo", "server", "NearbyCheckIn", data -> {
            if (Integer.valueOf(1).equals(data.get("version"))) message(data.get("player") + " 在附近签到");
        });
        VanillaMaster.onReady(() -> message("VanillaMaster 已连接 SpigotMaster"));
    }

    private static void message(String text) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.sendSystemMessage(Component.literal(text));
    }
}
