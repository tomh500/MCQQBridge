package top.luotiany1.mcqq.crossplay.menus;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventException;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;
import top.luotiany1.mcqq.crossplay.GalMenu;
import top.luotiany1.mcqq.crossplay.SpigotMasterGAL;

/** Adapts only the installed NeteasePets management inventory. */
final class NeteasePetsMenuBridge implements Listener {
    private static final int MAX_ACTIONS = 15;
    private static final String PET_MENU = "cn.luotiany1.NeteasePets.pet.PetMenu";
    private final Plugin plugin;
    private final SpigotMasterGAL masterGal;
    private final Class<?> holderType;
    private final RegisteredListener clickListener;
    private final Set<UUID> openingNative = new HashSet<>();

    NeteasePetsMenuBridge(Plugin plugin, SpigotMasterGAL masterGal, Plugin pets)
            throws ReflectiveOperationException {
        this.plugin = plugin;
        this.masterGal = masterGal;
        ClassLoader loader = pets.getClass().getClassLoader();
        Class<?> menuType = loader.loadClass(PET_MENU);
        holderType = loader.loadClass(PET_MENU + "$Holder");
        for (RegisteredListener candidate : InventoryClickEvent.getHandlerList().getRegisteredListeners()) {
            if (candidate.getPlugin() == pets && candidate.getListener().getClass() == menuType) {
                clickListener = candidate;
                return;
            }
        }
        throw new NoSuchMethodException(PET_MENU + " inventory click listener");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMenuOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player)) {
            return;
        }
        Player player = (Player) event.getPlayer();
        Inventory inventory = event.getInventory();
        if (openingNative.contains(player.getUniqueId()) || !masterGal.supportsBedrockForms(player)
                || !holderType.isInstance(inventory.getHolder()) || !clickListener.getPlugin().isEnabled()) {
            return;
        }
        List<GalMenu.Button> buttons = new ArrayList<>();
        List<Integer> slots = new ArrayList<>();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            ItemMeta meta = item == null ? null : item.getItemMeta();
            if (meta != null && meta.hasDisplayName()) {
                buttons.add(new GalMenu.Button(ChatColor.stripColor(meta.getDisplayName())));
                slots.add(slot);
            }
        }
        if (slots.isEmpty() || slots.size() > MAX_ACTIONS) {
            return;
        }
        int nativeIndex = buttons.size();
        buttons.add(new GalMenu.Button("打开原版菜单"));
        World world = player.getWorld();
        InventoryView view = event.getView();
        GalMenu form = new GalMenu(view.getTitle(), "", buttons);
        if (masterGal.showBedrockMenu(player, form, result -> {
            if (!player.isOnline() || player.isDead() || player.getWorld() != world
                    || !clickListener.getPlugin().isEnabled()) {
                return;
            }
            if (result == GalMenu.UNAVAILABLE || result == nativeIndex) {
                openNative(player, inventory);
            } else if (result >= 0 && result < slots.size()) {
                clickSlot(view, slots.get(result));
            }
        })) {
            event.setCancelled(true);
        }
    }

    private void clickSlot(InventoryView view, int slot) {
        InventoryClickEvent click = new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                slot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        // Use the owning listener's existing click path, with no event broadcast or item transaction.
        try {
            clickListener.callEvent(click);
        } catch (EventException failure) {
            plugin.getLogger().warning("NeteasePets menu click failed: " + failure.getCause());
        }
    }

    private void openNative(Player player, Inventory inventory) {
        UUID uuid = player.getUniqueId();
        openingNative.add(uuid);
        try {
            player.openInventory(inventory);
        } finally {
            openingNative.remove(uuid);
        }
    }
}
