package top.luotiany1.status;

import java.lang.reflect.Proxy;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;

public final class GuestProtectionTest {
    public static void main(String[] args) {
        GuestProtection protection = new GuestProtection();
        Block block = FarmProtectionTest.typed(Block.class, Material.CHEST);
        for (boolean allowed : new boolean[]{false, true}) {
            Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[]{Player.class}, (proxy, method, parameters) -> {
                    if (method.getName().equals("hasPermission")) return allowed;
                    return null;
                });
            BlockBreakEvent breaking = new BlockBreakEvent(block, player);
            protection.breakBlock(breaking);
            assert breaking.isCancelled() != allowed;
            PlayerInteractEvent opening = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
                null, block, BlockFace.UP);
            protection.interact(opening);
            assert opening.isCancelled() != allowed;
        }
        assert StatisticsExport.json("a\n\"\\").equals("\"a\\u000a\\\"\\\\\"");
        System.out.println("Visitor restrictions, player access and JSON escaping passed");
    }
}
