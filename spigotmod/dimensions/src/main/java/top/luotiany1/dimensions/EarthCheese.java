package top.luotiany1.dimensions;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

final class EarthCheese implements Listener {
    private static final String ID = "ration_block";
    private final DimensionPlugin plugin;

    EarthCheese(DimensionPlugin plugin) { this.plugin = plugin; }

    void register() { Bukkit.getPluginManager().registerEvents(this, plugin); }

    private NamespacedKey bites(Block block) {
        return new NamespacedKey(plugin, "bites/" + block.getY() + "/" + (block.getX() & 15)
                + "/" + (block.getZ() & 15));
    }

    private boolean cheese(Block block) {
        return block.getType() == org.bukkit.Material.SMOOTH_STONE && ID.equals(plugin.earthBlocks().idAt(block));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (!ID.equals(plugin.earthId(event.getItemInHand()))) return;
        if (!DimensionPlugin.canPlay(event.getPlayer())
                || !event.getBlock().getRelative(BlockFace.DOWN).getType().isSolid()) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void reset(BlockPlaceEvent event) {
        if (event.canBuild() && cheese(event.getBlock()))
            event.getBlock().getChunk().getPersistentDataContainer().remove(bites(event.getBlock()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void breakBlock(BlockBreakEvent event) {
        if (!cheese(event.getBlock())) return;
        event.setDropItems(false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void clear(BlockBreakEvent event) {
        if (cheese(event.getBlock()))
            event.getBlock().getChunk().getPersistentDataContainer().remove(bites(event.getBlock()));
    }

    @EventHandler(ignoreCancelled = true)
    public void unsupported(BlockPhysicsEvent event) {
        Block block = event.getBlock();
        if (block.getType() != org.bukkit.Material.SMOOTH_STONE
                || block.getRelative(BlockFace.DOWN).getType().isSolid() || !cheese(block)) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4) && cheese(block)
                    && !block.getRelative(BlockFace.DOWN).getType().isSolid()) remove(block);
        });
    }

    private void remove(Block block) {
        block.getChunk().getPersistentDataContainer().remove(bites(block));
        plugin.earthBlocks().removeMarked(block, ID);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void eat(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null || event.getHand() != EquipmentSlot.HAND
                || event.useInteractedBlock() == Event.Result.DENY || !cheese(block)) return;
        var player = event.getPlayer();
        if (player.getGameMode() == GameMode.SPECTATOR || !DimensionPlugin.canPlay(player)
                || player.getFoodLevel() >= 20 || player.isSneaking() && event.hasItem()) return;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK && event.getAction() != Action.LEFT_CLICK_BLOCK) return;
        event.setCancelled(true);
        var change = new FoodLevelChangeEvent(player, Math.min(20, player.getFoodLevel() + 2));
        Bukkit.getPluginManager().callEvent(change);
        if (change.isCancelled() || !cheese(block)) return;
        player.setFoodLevel(Math.clamp(change.getFoodLevel(), 0, 20));
        player.setSaturation(Math.min(player.getFoodLevel(), player.getSaturation() + 0.4f));
        player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_EAT, 1, 1);
        var data = block.getChunk().getPersistentDataContainer();
        var key = bites(block);
        int used = data.getOrDefault(key, PersistentDataType.INTEGER, 0) + 1;
        if (used >= 6) remove(block);
        else data.set(key, PersistentDataType.INTEGER, used);
    }
}
