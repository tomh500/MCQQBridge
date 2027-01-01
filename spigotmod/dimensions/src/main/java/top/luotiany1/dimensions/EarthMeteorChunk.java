package top.luotiany1.dimensions;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.AbstractArrow.PickupStatus;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Entity;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Galacticraft 3.0.12 ItemMeteorChunk and EntityMeteorChunk. */
final class EarthMeteorChunk implements Listener {
    static final String HOT = "legacy_meteor_throwable_hot", COLD = "legacy_meteor_throwable";
    static final int HEAT_TICKS = 1800, PERIOD = 20;
    private final DimensionPlugin plugin;
    private final NamespacedKey remaining, meteor;
    private final Material carrier;

    EarthMeteorChunk(DimensionPlugin plugin) {
        this.plugin = plugin;
        remaining = new NamespacedKey(plugin, "meteor_heat_ticks");
        meteor = new NamespacedKey(plugin, "meteor_projectile");
        carrier = plugin.earthItem(HOT, 1).getType();
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::cool, PERIOD, PERIOD);
    }

    static int cooled(int ticks) {
        return Math.max(0, Math.clamp(ticks, 0, HEAT_TICKS) - PERIOD);
    }

    // The original consumes half a heat unit each carried tick, starting with 900 units.
    private void cool() {
        for (var player : Bukkit.getOnlinePlayers()) {
            var inventory = player.getInventory();
            if (!inventory.contains(carrier)) continue;
            for (int slot = 0; slot < inventory.getSize(); slot++) {
                var item = inventory.getItem(slot);
                if (item == null || item.getType() != carrier || !HOT.equals(plugin.earthId(item))) continue;
                var meta = item.getItemMeta();
                var data = meta.getPersistentDataContainer();
                int ticks = cooled(data.getOrDefault(remaining, PersistentDataType.INTEGER, HEAT_TICKS));
                if (ticks == 0) {
                    var cold = plugin.earthItem(COLD, item.getAmount());
                    if (cold != null) inventory.setItem(slot, cold);
                } else {
                    data.set(remaining, PersistentDataType.INTEGER, ticks);
                    item.setItemMeta(meta);
                    inventory.setItem(slot, item);
                }
            }
        }
    }

    record Shot(String pickup, PickupStatus status, int burning) {}

    static Shot shot(String id, GameMode mode) {
        if (!HOT.equals(id) && !COLD.equals(id) && !"core_meteor_chunk".equals(id)) return null;
        if (mode != GameMode.SURVIVAL && mode != GameMode.CREATIVE) return null;
        return new Shot(HOT.equals(id) ? COLD : id,
                mode == GameMode.SURVIVAL ? PickupStatus.ALLOWED : PickupStatus.CREATIVE_ONLY,
                HOT.equals(id) ? 400 : 0);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void throwChunk(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.useItemInHand() == Event.Result.DENY
                || event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getItem() == null || event.getItem().getType() != carrier) return;
        var player = event.getPlayer();
        var inventory = player.getInventory();
        ItemStack held = inventory.getItemInMainHand().clone();
        var shot = shot(plugin.earthId(held), player.getGameMode());
        if (shot == null || !held.equals(event.getItem()) || !DimensionPlugin.canPlay(player)) return;
        if (event.getClickedBlock() != null && (event.useInteractedBlock() == Event.Result.DENY
                || !player.isSneaking() && event.getClickedBlock().getType().isInteractable())) return;
        event.setCancelled(true);
        var at = player.getEyeLocation();
        var pickup = plugin.earthItem(shot.pickup, 1);
        if (pickup == null) return;
        // The arrow alone applies ceil(speed * damage) and returns its single custom pickup.
        var arrow = player.getWorld().spawn(at, Arrow.class, entity -> {
            entity.setShooter(player);
            entity.setVelocity(at.getDirection().multiply(1.5));
            entity.setDamage(1.6);
            entity.setCritical(false);
            entity.setPickupStatus(PickupStatus.DISALLOWED);
            entity.setItem(pickup);
            entity.setFireTicks(shot.burning);
            entity.getPersistentDataContainer().set(meteor, PersistentDataType.BYTE, (byte) 1);
        });
        if (!arrow.isValid() || !held.equals(inventory.getItemInMainHand())) {
            arrow.remove();
            return;
        }
        if (shot.status == PickupStatus.ALLOWED) {
            held.setAmount(held.getAmount() - 1);
            inventory.setItemInMainHand(held);
        }
        arrow.setPickupStatus(shot.status);
        player.getWorld().playSound(at, Sound.ENTITY_ARROW_SHOOT, 1f, .6f);
    }

    private boolean marked(Entity entity) {
        return entity instanceof Arrow arrow && arrow.getPersistentDataContainer().has(meteor, PersistentDataType.BYTE);
    }

    @EventHandler(ignoreCancelled = true)
    public void combust(EntityCombustByEntityEvent event) {
        if (!marked(event.getCombuster())) return;
        if (event.getEntity() instanceof Enderman) event.setCancelled(true);
        else event.setDuration(Math.min(2f, event.getDuration()));
    }

    @EventHandler(ignoreCancelled = true)
    public void ignite(BlockIgniteEvent event) {
        if (marked(event.getIgnitingEntity())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void changeBlock(EntityChangeBlockEvent event) {
        if (marked(event.getEntity())) event.setCancelled(true);
    }
}
