package top.luotiany1.galdemo;

import java.util.function.IntConsumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

final class ExpeditionInventory implements Listener {
    static void open(Plugin plugin, Player player, IntConsumer onChoice) {
        player.openInventory(new Menu(plugin, player, onChoice).getInventory());
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Inventory inventory = event.getView().getTopInventory();
        if (!(inventory.getHolder() instanceof Menu)) {
            return;
        }
        event.setCancelled(true);
        Menu menu = (Menu) inventory.getHolder();
        int index = event.getRawSlot();
        if (event.getWhoClicked() != menu.player || index < 0 || index > 1 || menu.selected) {
            return;
        }
        menu.selected = true;
        // Closing an inventory while Bukkit processes the click can corrupt its state.
        Bukkit.getScheduler().runTask(menu.plugin, () -> {
            if (menu.player.isOnline() && menu.player.getOpenInventory().getTopInventory().getHolder() == menu) {
                menu.player.closeInventory();
                menu.onChoice.accept(index);
            }
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Menu) {
            event.setCancelled(true);
        }
    }

    private static final class Menu implements InventoryHolder {
        private final Plugin plugin;
        private final Player player;
        private final IntConsumer onChoice;
        private final Inventory inventory;
        private boolean selected;

        private Menu(Plugin plugin, Player player, IntConsumer onChoice) {
            this.plugin = plugin;
            this.player = player;
            this.onChoice = onChoice;
            inventory = Bukkit.createInventory(this, 9, "探险手册");
            inventory.setItem(0, icon(Material.COMPASS, "签到"));
            inventory.setItem(1, icon(Material.BOOK, "查看通信能力"));
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        private static ItemStack icon(Material material, String name) {
            ItemStack icon = new ItemStack(material);
            ItemMeta meta = icon.getItemMeta();
            meta.setDisplayName(name);
            icon.setItemMeta(meta);
            return icon;
        }
    }
}
