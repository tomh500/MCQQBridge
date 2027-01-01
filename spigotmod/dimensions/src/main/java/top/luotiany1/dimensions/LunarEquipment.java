package top.luotiany1.dimensions;

import java.util.List;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import top.luotiany1.mcqq.crossplay.GalMenu;
import static top.luotiany1.dimensions.LunarMaterials.Part;

final class LunarEquipment implements Listener {
    private static final List<Part> TANKS = List.of(Part.LIGHT_TANK, Part.MEDIUM_TANK, Part.HEAVY_TANK);
    private final DimensionPlugin plugin;
    private final LunarMaterials materials;

    LunarEquipment(DimensionPlugin plugin, LunarMaterials materials) {
        this.plugin = plugin;
        this.materials = materials;
    }

    void open(Player player) {
        if (!DimensionPlugin.canPlay(player)) return;
        var inventory = player.getInventory();
        String description = "头部：" + worn(inventory.getHelmet()) + " · 胸部：" + worn(inventory.getChestplate())
                + " · 副手：" + worn(inventory.getItemInOffHand());
        plugin.openActions(player, "太空装备", description, List.of(
                new GalMenu.Button("穿戴或取下面罩", "textures/ui/shenggaladimensions/mask.png"),
                new GalMenu.Button("穿戴或取下供氧装置", "textures/ui/shenggaladimensions/gear.png"),
                new GalMenu.Button("装上或取下氧气罐", "textures/ui/shenggaladimensions/tank.png")),
                List.of(Material.IRON_HELMET, Material.CHAINMAIL_CHESTPLATE,
                Material.GLASS_BOTTLE), choice -> {
            switch (choice) {
                case 0 -> toggle(player, EquipmentSlot.HEAD, List.of(Part.MASK));
                case 1 -> toggle(player, EquipmentSlot.CHEST, List.of(Part.GEAR));
                case 2 -> toggle(player, EquipmentSlot.OFF_HAND, TANKS);
                default -> throw new IllegalArgumentException("Unknown equipment choice");
            }
        }, true);
    }

    private String worn(ItemStack item) {
        var tank = EarthOxygen.Tank.find(plugin.earthId(item));
        if (tank != null) return "氧气罐 " + Math.ceilDiv(tank.ticks(plugin, item), 20) + " 秒";
        Part part = materials.partOf(item);
        return part != null ? part.name : item == null || item.getType().isAir() ? "空" : "被占用";
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onUse(PlayerInteractEvent event) {
        Action action = event.getAction();
        if ((action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK)
                || event.getHand() != EquipmentSlot.HAND
                || !DimensionPlugin.canPlay(event.getPlayer())
                || event.useItemInHand() == Event.Result.DENY
                || (event.getClickedBlock() != null && event.useInteractedBlock() == Event.Result.DENY)) return;
        Part part = materials.partOf(event.getItem());
        if (part == null) return;
        if (event.getClickedBlock() != null && EarthOxygen.COMPRESSOR.equals(
                plugin.earthBlocks().idAt(event.getClickedBlock()))) return;
        EquipmentSlot target = switch (part) {
            case MASK -> EquipmentSlot.HEAD;
            case GEAR -> EquipmentSlot.CHEST;
            case LIGHT_TANK, MEDIUM_TANK, HEAVY_TANK -> EquipmentSlot.OFF_HAND;
            default -> null;
        };
        if (target == null) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        equip(player, target, player.getInventory().getHeldItemSlot());
    }

    private void toggle(Player player, EquipmentSlot target, List<Part> choices) {
        if (!DimensionPlugin.canPlay(player)) return;
        var inventory = player.getInventory();
        ItemStack worn = inventory.getItem(target);
        Part part = materials.partOf(worn);
        if ((part != null && choices.contains(part)) || (target == EquipmentSlot.OFF_HAND
                && EarthOxygen.Tank.find(plugin.earthId(worn)) != null)) {
            inventory.setItem(target, null);
            plugin.giveItem(player, worn);
            player.sendMessage("已取下" + (part == null ? "空氧气罐" : part.name) + "。");
            return;
        }
        for (Part choice : choices) {
            int index = materials.find(player, choice);
            if (index >= 0) {
                equip(player, target, index);
                return;
            }
        }
        player.sendMessage("背包里没有对应的太空装备。");
    }

    private void equip(Player player, EquipmentSlot target, int source) {
        var inventory = player.getInventory();
        ItemStack occupied = inventory.getItem(target);
        if (occupied != null && !occupied.getType().isAir()) {
            player.sendMessage("请先清空对应的装备栏。");
            return;
        }
        ItemStack from = inventory.getItem(source);
        Part part = materials.partOf(from);
        if (part == null) return;
        ItemStack one = from.clone();
        one.setAmount(1);
        from.setAmount(from.getAmount() - 1);
        inventory.setItem(source, from.getAmount() == 0 ? null : from);
        inventory.setItem(target, one);
        player.sendMessage("已装备" + part.name + "。");
    }
}
