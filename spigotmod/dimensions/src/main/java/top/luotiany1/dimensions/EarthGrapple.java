package top.luotiany1.dimensions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Vector;

/** One non-damaging, block-only tether per player. No persistent projectile entity. */
final class EarthGrapple implements Listener {
    static final String ID = "asteroids_grapple";
    static final int DURABILITY = 384;
    private static final double RANGE = 40, SPEED = 3;
    private final DimensionPlugin plugin;
    private final Map<UUID, Shot> shots = new HashMap<>();

    EarthGrapple(DimensionPlugin plugin) { this.plugin = plugin; }

    static boolean apply(String id, int amount, ItemMeta meta) {
        if (!ID.equals(id)) return true;
        if (amount != 1) return false;
        meta.setMaxStackSize(1);
        ((Damageable) meta).setMaxDamage(DURABILITY);
        meta.setLore(List.of("右击发射 · 消耗一根线 · 再次右击松开"));
        return true;
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!shots.isEmpty()) shots.entrySet().removeIf(entry ->
                    !entry.getValue().advance(Bukkit.getPlayer(entry.getKey())));
        }, 1, 1);
    }

    private boolean allowed(Player player) {
        return player != null && player.isOnline() && !player.isDead() && !player.isInsideVehicle()
                && !player.isGliding() && !player.isFlying() && plugin.earthWorld(player.getWorld())
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.CREATIVE)
                && DimensionPlugin.canPlay(player);
    }

    static boolean canFire(boolean creative, boolean infinity, int stringSlot) {
        return creative || infinity || stringSlot >= 0;
    }

    static int stringSlot(ItemStack[] bag) {
        for (int i = 0; i < bag.length; i++) {
            ItemStack item = bag[i];
            if (item != null && item.getType() == Material.STRING && item.getAmount() > 0 && !item.hasItemMeta()) return i;
        }
        return -1;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void fire(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !event.hasItem()
                || event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.useItemInHand() == Event.Result.DENY
                || event.getClickedBlock() != null && event.useInteractedBlock() == Event.Result.DENY
                || !ID.equals(plugin.earthId(event.getItem()))) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (shots.remove(player.getUniqueId()) != null || !allowed(player)) return;
        var inventory = player.getInventory();
        var hook = inventory.getItemInMainHand();
        if (!ID.equals(plugin.earthId(hook))) return;
        if (hook.getAmount() != 1) {
            player.sendMessage("请先将旧版牵引钩拆分为单件。");
            return;
        }
        boolean creative = player.getGameMode() == GameMode.CREATIVE;
        int slot = stringSlot(inventory.getStorageContents());
        if (!canFire(creative, hook.containsEnchantment(Enchantment.INFINITY), slot)) {
            player.sendMessage("发射牵引钩需要一根普通的线。");
            return;
        }
        boolean paid = !creative && slot >= 0;
        if (!creative) {
            var meta = (Damageable) hook.getItemMeta();
            apply(ID, 1, meta);
            if (!meta.isUnbreakable() && ThreadLocalRandom.current().nextInt(1 + meta.getEnchantLevel(Enchantment.UNBREAKING)) == 0) {
                meta.setDamage(meta.getDamage() + 1);
            }
            if (meta.getDamage() >= DURABILITY) {
                inventory.setItemInMainHand(null);
                player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1, 1);
            } else {
                hook.setItemMeta(meta);
                inventory.setItemInMainHand(hook);
            }
            if (paid) {
                var string = inventory.getItem(slot);
                string.setAmount(string.getAmount() - 1);
                inventory.setItem(slot, string.getAmount() == 0 ? null : string);
            }
        }
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_ARROW_SHOOT, 1, 1.2f);
        shots.put(player.getUniqueId(), new Shot(player.getEyeLocation(), paid));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent event) { shots.remove(event.getPlayer().getUniqueId()); }

    @EventHandler
    public void quit(PlayerQuitEvent event) { shots.remove(event.getPlayer().getUniqueId()); }

    static double step(double traveled) { return Math.clamp(RANGE - traveled, 0, SPEED); }

    static Vector pull(Vector player, Vector anchor) {
        return anchor.clone().subtract(player).multiply(1.0 / 16);
    }

    static boolean recover(boolean paid, int age, double distanceSquared) {
        return paid && age >= 7 && distanceSquared < 10;
    }

    // A three-block segment may straddle a corner even when its two endpoints are loaded.
    private static boolean loaded(Location start, Location end) {
        var world = start.getWorld();
        if (end.getBlockY() < world.getMinHeight() || end.getBlockY() >= world.getMaxHeight()
                || !world.getWorldBorder().isInside(end)) return false;
        for (int x = Math.min(start.getBlockX(), end.getBlockX()) >> 4;
                x <= Math.max(start.getBlockX(), end.getBlockX()) >> 4; x++) {
            for (int z = Math.min(start.getBlockZ(), end.getBlockZ()) >> 4;
                    z <= Math.max(start.getBlockZ(), end.getBlockZ()) >> 4; z++) {
                if (!world.isChunkLoaded(x, z)) return false;
            }
        }
        return true;
    }

    private final class Shot {
        private Location tip;
        private final Vector direction;
        private final boolean paid;
        private double traveled;
        private Block anchor;
        private BlockData original;
        private Vector previous;
        private int age;
        private int stalled;

        Shot(Location eye, boolean paid) {
            tip = eye;
            direction = eye.getDirection();
            this.paid = paid;
        }

        boolean advance(Player player) {
            if (!allowed(player) || player.getWorld() != tip.getWorld()
                    || player.getEyeLocation().distanceSquared(tip) > RANGE * RANGE) return false;
            if (anchor == null) {
                double length = step(traveled);
                if (length <= 0) return false;
                var end = tip.clone().add(direction.clone().multiply(length));
                if (!loaded(tip, end)) return false;
                var hit = tip.getWorld().rayTraceBlocks(tip, direction, length, FluidCollisionMode.NEVER, true);
                if (hit == null || hit.getHitBlock() == null) {
                    tip = end;
                    traveled += length;
                    tip.getWorld().spawnParticle(Particle.CRIT, tip, 2, .03, .03, .03, 0);
                    return traveled < RANGE;
                }
                anchor = hit.getHitBlock();
                original = anchor.getBlockData();
                var point = hit.getHitPosition().subtract(direction.clone().multiply(.05));
                tip = point.toLocation(tip.getWorld());
                tip.getWorld().playSound(tip, Sound.ENTITY_ARROW_HIT, 1, 1.2f);
            }
            if (++age > 1200 || !anchor.getWorld().isChunkLoaded(anchor.getX() >> 4, anchor.getZ() >> 4)
                    || !original.equals(anchor.getBlockData())) return false;
            Vector pos = player.getLocation().toVector();
            double distance = pos.distanceSquared(tip.toVector());
            stalled = previous != null && previous.distanceSquared(pos) < .01 ? stalled + 1 : 0;
            previous = pos;
            if (age >= 7 && (distance < 2.56 || stalled >= 5)) {
                if (recover(paid, age, distance)) {
                    plugin.giveItem(player, new ItemStack(Material.STRING));
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, .3f, 1.6f);
                }
                return false;
            }
            var velocity = pull(pos, tip.toVector());
            if (!loaded(player.getLocation(), player.getLocation().add(velocity))) return false;
            player.setVelocity(velocity);
            if (velocity.getY() > 0) player.setFallDistance(0);
            if ((age & 1) == 0) {
                var eye = player.getEyeLocation();
                var delta = tip.toVector().subtract(eye.toVector()).multiply(.125);
                for (int i = 0; i < 8; i++) player.spawnParticle(Particle.CRIT, eye.add(delta), 1, 0, 0, 0, 0);
            }
            return true;
        }
    }
}
