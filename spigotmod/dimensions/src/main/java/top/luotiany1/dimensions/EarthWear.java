package top.luotiany1.dimensions;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

final class EarthWear implements Listener {
    record Armor(EquipmentSlot slot, int points, int durability) {}
    private static final String CHUTE = "legacy_parachute_";
    private final DimensionPlugin plugin;
    private final NamespacedKey harness;
    private final Map<UUID, Integer> open = new HashMap<>();

    EarthWear(DimensionPlugin plugin) {
        this.plugin = plugin;
        harness = new NamespacedKey(plugin, "parachute_wearer");
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!open.isEmpty()) open.entrySet().removeIf(entry ->
                    !descend(Bukkit.getPlayer(entry.getKey()), entry.getValue()));
        }, 1, 1);
    }

    static Armor armor(String id) {
        return switch (id) {
            case "core_steel_helmet", "legacy_heavy_duty_helmet" -> new Armor(EquipmentSlot.HEAD, 3, 330);
            case "core_steel_chestplate", "legacy_heavy_duty_chestplate" -> new Armor(EquipmentSlot.CHEST, 8, 480);
            case "core_steel_leggings", "legacy_heavy_duty_leggings" -> new Armor(EquipmentSlot.LEGS, 6, 450);
            case "core_steel_boots", "legacy_heavy_duty_boots" -> new Armor(EquipmentSlot.FEET, 3, 390);
            case null, default -> null;
        };
    }

    static String color(String id) {
        if ("core_parachute".equals(id)) return "white";
        if (id == null || !id.startsWith(CHUTE)) return null;
        String suffix = id.substring(CHUTE.length());
        return switch (suffix) {
            case "pink_meta_9" -> "magenta";
            case "pink_meta_11" -> "pink";
            default -> EarthRecipeBook.COLORS.contains(suffix) ? suffix : null;
        };
    }

    static boolean apply(String id, int amount, ItemMeta meta) {
        Armor piece = armor(id);
        if (piece == null && color(id) == null) return true;
        if (amount != 1) return false;
        meta.setMaxStackSize(1);
        if (piece == null) {
            meta.setLore(List.of("右键穿脱 · 在地球下落时右键开伞"));
            return true;
        }
        ((Damageable) meta).setMaxDamage(piece.durability());
        meta.setEnchantable(12);
        var equip = meta.getEquippable();
        equip.setSlot(piece.slot());
        equip.setModel(NamespacedKey.minecraft("iron"));
        equip.setDamageOnHurt(true);
        equip.setSwappable(false);
        meta.setEquippable(equip);
        meta.removeAttributeModifier(Attribute.ARMOR);
        meta.addAttributeModifier(Attribute.ARMOR, new AttributeModifier(
                new NamespacedKey("shenggaladimensions", "steel_" + piece.slot().name().toLowerCase(Locale.ROOT)),
                piece.points(), AttributeModifier.Operation.ADD_NUMBER, piece.slot().getGroup()));
        return true;
    }

    private static boolean allowed(Player player) {
        return player != null && player.isOnline() && !player.isDead()
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.CREATIVE)
                && DimensionPlugin.canPlay(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void use(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !event.hasItem()
                || (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)
                || event.useItemInHand() == Event.Result.DENY
                || (event.getClickedBlock() != null && event.useInteractedBlock() == Event.Result.DENY)) return;
        String id = plugin.earthId(event.getItem());
        Armor piece = armor(id);
        if (piece == null && color(id) == null) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!allowed(player)) return;
        var inventory = player.getInventory();
        var stack = inventory.getItemInMainHand();
        if (!id.equals(plugin.earthId(stack))) return;
        if (piece != null) {
            ItemStack occupied = inventory.getItem(piece.slot());
            if (occupied != null && !occupied.getType().isAir()) {
                player.sendMessage("请先取下对应部位的装备。");
                return;
            }
            // Old catalog copies may still be stackable paper without armor components.
            ItemStack one = stack.clone();
            one.setAmount(1);
            var meta = one.getItemMeta();
            apply(id, 1, meta);
            one.setItemMeta(meta);
            stack.setAmount(stack.getAmount() - 1);
            inventory.setItemInMainHand(stack.getAmount() == 0 ? null : stack);
            inventory.setItem(piece.slot(), one);
            return;
        }
        if (stack.getAmount() > 1) {
            player.sendMessage("请先将旧版降落伞拆为单件。");
            return;
        }
        boolean airborne = canDescend(player) && player.getVelocity().getY() < 0;
        if (worn(player, stack) && (!airborne || open.containsKey(player.getUniqueId()))) {
            remove(player);
            player.sendMessage("已取下降落伞。");
            return;
        }
        if (!worn(player, stack)) {
            remove(player);
            var meta = stack.getItemMeta();
            apply(id, 1, meta);
            meta.getPersistentDataContainer().set(harness, PersistentDataType.STRING, player.getUniqueId().toString());
            meta.setLore(List.of("已穿戴 · 留在主背包内，回到地球上空时自动开伞"));
            stack.setItemMeta(meta);
            inventory.setItemInMainHand(stack);
        }
        if (airborne) deploy(player, inventory.getHeldItemSlot());
        else player.sendMessage("已穿戴降落伞。");
    }

    private boolean worn(Player player, ItemStack stack) {
        return color(plugin.earthId(stack)) != null && stack.getAmount() == 1 && player.getUniqueId().toString()
                .equals(stack.getItemMeta().getPersistentDataContainer().get(harness, PersistentDataType.STRING));
    }

    private void remove(Player player) {
        open.remove(player.getUniqueId());
        var inventory = player.getInventory();
        for (int i = 0; i < 36; i++) {
            var stack = inventory.getItem(i);
            if (!worn(player, stack)) continue;
            var meta = stack.getItemMeta();
            meta.getPersistentDataContainer().remove(harness);
            apply(plugin.earthId(stack), 1, meta);
            stack.setItemMeta(meta);
            inventory.setItem(i, stack);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void arrive(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        open.remove(player.getUniqueId());
        if (!plugin.earthWorld(player.getWorld())) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!allowed(player) || !canDescend(player)) return;
            for (int i = 0; i < 36; i++) {
                if (worn(player, player.getInventory().getItem(i))) {
                    deploy(player, i);
                    return;
                }
            }
        });
    }

    private boolean canDescend(Player player) {
        return plugin.earthWorld(player.getWorld()) && !player.isOnGround() && !player.isFlying()
                && !player.isInsideVehicle() && !player.isGliding() && !player.isInWater();
    }

    private void deploy(Player player, int slot) {
        open.put(player.getUniqueId(), slot);
        player.setFallDistance(0);
        player.sendMessage("降落伞已打开。");
    }

    static Vector brake(Vector velocity) {
        return new Vector(velocity.getX() * .5, Math.max(-.5, velocity.getY()), velocity.getZ() * .5);
    }

    private boolean descend(Player player, int slot) {
        if (!allowed(player) || !canDescend(player)) return false;
        var stack = player.getInventory().getItem(slot);
        if (!worn(player, stack)) return false;
        player.setFallDistance(0);
        var velocity = player.getVelocity();
        if (velocity.getY() < -.5) player.setVelocity(brake(velocity));
        if (player.getTicksLived() % 5 == 0) {
            var dye = DyeColor.valueOf(color(plugin.earthId(stack)).toUpperCase(Locale.ROOT));
            player.getWorld().spawnParticle(Particle.DUST, player.getLocation().add(0, 2.7, 0), 10,
                    .7, .08, .7, 0, new Particle.DustOptions(dye.getColor(), 1.5f));
        }
        return true;
    }
}
