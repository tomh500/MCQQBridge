package top.luotiany1.dimensions;

import java.util.Arrays;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import top.luotiany1.mcqq.crossplay.GalMenu;

/** Both menu transports submit only a button index. Resolve inputs again on the server. */
record EarthFluidMenu(DimensionPlugin plugin, Player player, Block block, String id) {
    record Option(Material icon, String label, Runnable action) {}

    boolean valid() {
        var world = block.getWorld();
        return plugin.isEnabled() && player.isOnline() && !player.isDead()
                && player.getGameMode() != GameMode.SPECTATOR && DimensionPlugin.canPlay(player)
                && player.getWorld() == world && world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                && world.getWorldBorder().isInside(block.getLocation())
                && player.getLocation().distanceSquared(block.getLocation().add(.5, .5, .5)) <= 36
                && id.equals(plugin.earthBlocks().idAt(block));
    }

    void open(String title, String state, Option... options) {
        if (!valid()) return;
        var buttons = Arrays.stream(options).map(o -> new GalMenu.Button(o.label)).toList();
        var icons = Arrays.stream(options).map(Option::icon).toList();
        long start = block.getWorld().getGameTime();
        var used = new java.util.concurrent.atomic.AtomicBoolean();
        IntConsumer select = index -> {
            if (index >= 0 && index < options.length && valid()
                    && block.getWorld().getGameTime() - start <= 1200 && !used.getAndSet(true)) {
                options[index].action.run();
            }
        };
        plugin.machineMenu(player, new GalMenu(title, state, buttons), select, () -> {
            if (valid()) plugin.openActions(player, title, state, buttons, icons, select, false);
        });
    }

    int find(Predicate<ItemStack> accepts) {
        var stacks = player.getInventory().getStorageContents();
        for (int i = 0; i < stacks.length; i++) {
            var stack = stacks[i];
            if (stack != null && !stack.getType().isAir() && accepts.test(stack)) return i;
        }
        return -1;
    }
}
