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
    private final java.util.Map<String, ItemStack> published;

    SpaceItems(java.util.Map<String, ItemStack> published) {
        this.published = java.util.Map.copyOf(published);
    }

    boolean canCreate(Player player, String key) {
        return player.getGameMode() == org.bukkit.GameMode.CREATIVE
                && DimensionPlugin.canPlay(player) && published.containsKey(key);
    }

    private static boolean owned(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        var meta = item.getItemMeta();
        return meta != null && ((meta.hasItemModel() && NAMESPACE.equals(meta.getItemModel().getNamespace()))
                || meta.getPersistentDataContainer().getKeys().stream()
                        .anyMatch(key -> NAMESPACE.equals(key.getNamespace())));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (owned(event.getItemInHand()) && !DimensionPlugin.canPlay(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent event) {
        if (owned(event.getItem()) && !DimensionPlugin.canPlay(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && owned(event.getItem().getItemStack())
                && !DimensionPlugin.canPlay(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void inventory(InventoryClickEvent event) {
        if (event instanceof InventoryCreativeEvent creative && owned(event.getCursor())) {
            ItemStack cursor = creative.getCursor();
            var meta = cursor.getItemMeta();
            String key = meta.hasItemModel() ? meta.getItemModel().toString() : "";
            ItemStack template = published.get(key);
            if (!(event.getWhoClicked() instanceof Player player) || !canCreate(player, key)
                    || template.getType() != cursor.getType() || cursor.getAmount() < 1
                    || cursor.getAmount() > template.getMaxStackSize()) {
                event.setCancelled(true);
                return;
            }
            // Keep the server template even when Master creative sync is disabled.
            var stack = template.clone();
            stack.setAmount(cursor.getAmount());
            creative.setCursor(stack);
        } else if (event.getClickedInventory() == event.getView().getTopInventory()
                && owned(event.getCurrentItem()) && !DimensionPlugin.canPlay(event.getWhoClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void dispense(BlockDispenseEvent event) {
        if (owned(event.getItem())) event.setCancelled(true);
    }
}
