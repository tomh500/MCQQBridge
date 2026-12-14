package top.luotiany1.dimensions;

import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import top.luotiany1.mcqq.crossplay.GalMenu;
import static top.luotiany1.dimensions.LunarMaterials.Part;

/** The interaction entity owns the saved state. Its visual is saved as a passenger. */
final class RocketPlatform implements Listener {
    static final String PAD_ID = "flight_platform_parts";
    private final DimensionPlugin plugin;
    private final LunarMaterials materials;
    private final CatalogBlocks blocks;
    private final NamespacedKey tierKey;
    private final NamespacedKey ownerKey;
    private final NamespacedKey fuelKey;

    RocketPlatform(DimensionPlugin plugin, LunarMaterials materials, CatalogBlocks blocks) {
        this.plugin = plugin;
        this.materials = materials;
        this.blocks = blocks;
        tierKey = new NamespacedKey(plugin, "deployed_rocket");
        ownerKey = new NamespacedKey(plugin, "rocket_owner");
        fuelKey = new NamespacedKey(plugin, "rocket_fuel");
    }

    static int capacity(Part part) {
        return switch (part) {
            case ROCKET -> 1;
            case ROCKET_T2, CARGO_ROCKET -> 2;
            case ROCKET_T3 -> 3;
            default -> 0;
        };
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlatformUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND
                || event.getBlockFace() != BlockFace.UP || !canUse(event.getPlayer())) return;
        Block center = event.getClickedBlock();
        if (!PAD_ID.equals(blocks.idAt(center))) return;
        Player player = event.getPlayer();
        var rocket = rocketAt(center);
        if (rocket != null) {
            event.setCancelled(true);
            open(player, rocket);
            return;
        }
        Part tier = materials.partOf(event.getItem());
        if (tier == null || capacity(tier) == 0) return;
        event.setCancelled(true);
        if (!complete(center)) {
            player.sendMessage("请用九块航行平台组件铺成同一高度的 3×3 平台，并右击正中央。");
            return;
        }
        if (!center.getRelative(BlockFace.UP).getType().isAir()
                || !center.getRelative(0, 2, 0).getType().isAir()
                || !center.getRelative(0, 3, 0).getType().isAir()) {
            player.sendMessage("请清空平台中心上方三格。");
            return;
        }
        deploy(player, center, tier);
    }

    private void deploy(Player player, Block center, Part tier) {
        int slot = player.getInventory().getHeldItemSlot();
        Location location = rocketLocation(center);
        var world = center.getWorld();
        var rocket = world.spawn(location, Interaction.class, entity -> {
            entity.setPersistent(true);
            entity.setInvulnerable(true);
            entity.setInteractionWidth(0.9f);
            entity.setInteractionHeight(2.0f);
            var data = entity.getPersistentDataContainer();
            data.set(tierKey, PersistentDataType.STRING, tier.id());
            data.set(ownerKey, PersistentDataType.STRING, player.getUniqueId().toString());
            data.set(fuelKey, PersistentDataType.INTEGER, 0);
        });
        if (!rocket.isValid()) return;
        ItemDisplay display = null;
        try {
            display = world.spawn(location, ItemDisplay.class, entity -> {
                entity.setPersistent(true);
                entity.setInvulnerable(true);
                entity.setBillboard(Display.Billboard.VERTICAL);
                ItemStack model = materials.partItem(tier);
                entity.setItemStack(model.getItemMeta().hasItemModel() ? model : new ItemStack(Material.FIREWORK_ROCKET));
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            });
            if (!display.isValid() || !rocket.addPassenger(display)) {
                remove(rocket, display);
                player.sendMessage("火箭部署失败，物品已保留。");
                return;
            }
        } catch (RuntimeException error) {
            remove(rocket, display);
            throw error;
        }
        if (materials.partOf(player.getInventory().getItem(slot)) != tier) {
            remove(rocket, display);
            return;
        }
        take(player, slot);
        player.sendMessage("已部署" + tier.name + "。右击火箭或平台中心整备。");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRocketUse(PlayerInteractAtEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !(event.getRightClicked() instanceof Interaction rocket)
                || tier(rocket) == null) return;
        event.setCancelled(true);
        if (canUse(event.getPlayer())) open(event.getPlayer(), rocket);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void retainOccupiedPad(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!PAD_ID.equals(blocks.idAt(block))) return;
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (rocketAt(block.getRelative(x, 0, z)) != null) {
                    event.setCancelled(true);
                    event.getPlayer().sendMessage("请先回收平台上的火箭。");
                    return;
                }
            }
        }
    }

    private void open(Player player, Interaction rocket) {
        Part part = tier(rocket);
        int reserve = fuel(rocket, part);
        UUID id = rocket.getUniqueId();
        plugin.openActions(player, part.name + "整备", "燃料 " + reserve + " / " + capacity(part), List.of(
                new GalMenu.Button("加注一罐燃料", "textures/ui/shenggaladimensions/fuel.png"),
                new GalMenu.Button("回收火箭", "textures/ui/shenggaladimensions/rocket.png")), List.of(
                Material.BLAZE_POWDER, Material.FIREWORK_ROCKET), choice -> {
            if (!(Bukkit.getEntity(id) instanceof Interaction current) || !current.isValid()
                    || current.getWorld() != player.getWorld()
                    || !canUse(player) || player.getLocation().distanceSquared(current.getLocation()) > 36) return;
            if (!player.getUniqueId().toString().equals(current.getPersistentDataContainer()
                    .get(ownerKey, PersistentDataType.STRING))) {
                player.sendMessage("只有部署者可以整备或回收这枚火箭。");
                return;
            }
            if (choice == 0) refuel(player, current, part);
            else recover(player, current, part);
        }, true);
    }

    private void refuel(Player player, Interaction rocket, Part part) {
        int current = fuel(rocket, part);
        if (current == capacity(part)) {
            player.sendMessage("燃料已经加满。");
            return;
        }
        int slot = materials.find(player, Part.FUEL);
        if (slot < 0) {
            player.sendMessage("背包里没有可用的燃料罐。");
            return;
        }
        take(player, slot);
        rocket.getPersistentDataContainer().set(fuelKey, PersistentDataType.INTEGER, current + 1);
        player.sendMessage("已加注燃料 " + (current + 1) + " / " + capacity(part) + "。");
    }

    private void recover(Player player, Interaction rocket, Part part) {
        int stored = fuel(rocket, part);
        for (var passenger : rocket.getPassengers()) {
            if (passenger instanceof ItemDisplay) passenger.remove();
        }
        rocket.remove();
        plugin.giveItem(player, materials.partItem(part));
        if (stored > 0) plugin.giveItem(player, materials.item(Part.FUEL.id(), stored));
    }

    private int fuel(Interaction rocket, Part part) {
        return Math.clamp(rocket.getPersistentDataContainer().getOrDefault(fuelKey, PersistentDataType.INTEGER, 0),
                0, capacity(part));
    }

    private void take(Player player, int slot) {
        ItemStack held = player.getInventory().getItem(slot);
        held.setAmount(held.getAmount() - 1);
        player.getInventory().setItem(slot, held.getAmount() > 0 ? held : null);
    }

    private Part tier(Interaction rocket) {
        String id = rocket.getPersistentDataContainer().get(tierKey, PersistentDataType.STRING);
        for (Part part : Part.values()) if (part.id().equals(id) && capacity(part) > 0) return part;
        return null;
    }

    private boolean complete(Block center) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                Block tile = center.getRelative(x, 0, z);
                if (!tile.getWorld().isChunkLoaded(tile.getX() >> 4, tile.getZ() >> 4)
                        || !PAD_ID.equals(blocks.idAt(tile))) return false;
            }
        }
        return true;
    }

    private Interaction rocketAt(Block center) {
        return center.getWorld().getNearbyEntities(rocketLocation(center), 0.45, 0.25, 0.45).stream()
                .filter(Interaction.class::isInstance).map(Interaction.class::cast)
                .filter(rocket -> rocket.isValid() && tier(rocket) != null
                        && center.equals(rocket.getLocation().getBlock().getRelative(BlockFace.DOWN)))
                .findFirst().orElse(null);
    }

    private static Location rocketLocation(Block center) {
        return center.getLocation().add(0.5, 1, 0.5);
    }

    private static boolean canUse(Player player) {
        return player.hasPermission(DimensionPlugin.ACCESS)
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.CREATIVE);
    }

    private static void remove(Interaction rocket, ItemDisplay display) {
        if (display != null) display.remove();
        rocket.remove();
    }
}
