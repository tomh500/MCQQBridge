package top.luotiany1.dimensions;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

/** Protect tagged items without affecting ordinary paper, iron, stone or other carriers. */
final class SpaceItems implements Listener {
    private static final String NAMESPACE = "shenggaladimensions";

    private static boolean owned(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        var meta = item.getItemMeta();
        return meta != null && ((meta.hasItemModel() && NAMESPACE.equals(meta.getItemModel().getNamespace()))
                || meta.getPersistentDataContainer().getKeys().stream()
                        .anyMatch(key -> NAMESPACE.equals(key.getNamespace())));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (owned(event.getItemInHand()) && !event.getPlayer().hasPermission(SpaceAccess.USE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent event) {
        if (owned(event.getItem()) && !event.getPlayer().hasPermission(SpaceAccess.USE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && owned(event.getItem().getItemStack())
                && !player.hasPermission(SpaceAccess.USE)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void inventory(InventoryClickEvent event) {
        if (event instanceof InventoryCreativeEvent && owned(event.getCursor())
                && (!event.getWhoClicked().hasPermission(SpaceAccess.USE)
                || !event.getWhoClicked().hasPermission(SpaceAccess.ADMIN))) {
            event.setCancelled(true);
        } else if (event.getClickedInventory() == event.getView().getTopInventory()
                && owned(event.getCurrentItem()) && !event.getWhoClicked().hasPermission(SpaceAccess.USE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void dispense(BlockDispenseEvent event) {
        if (owned(event.getItem())) event.setCancelled(true);
    }
}
