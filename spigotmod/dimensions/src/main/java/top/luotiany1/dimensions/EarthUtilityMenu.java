package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Bind the selected action to the main-hand stack shown in the panel. */
final class EarthUtilityMenu {
    private final List<EarthFluidMenu.Option> actions = new ArrayList<>();
    private boolean used;

    void add(String label, Material icon, Runnable action) {
        actions.add(new EarthFluidMenu.Option(icon, label, action));
    }

    void open(DimensionPlugin plugin, Player player, Block block, String id, String info, Runnable refresh) {
        add("刷新状态", Material.CLOCK, refresh);
        var held = player.getInventory().getItemInMainHand().clone();
        var options = actions.stream().map(option -> new EarthFluidMenu.Option(option.icon(), option.label(), () -> {
            if (used) return;
            used = true;
            if (held.equals(player.getInventory().getItemInMainHand())) option.action().run();
            else refresh.run();
        })).toArray(EarthFluidMenu.Option[]::new);
        new EarthFluidMenu(plugin, player, block, id).open(LunarBlockCatalog.find(id).orElseThrow().displayName(),
                info, options);
    }
}
