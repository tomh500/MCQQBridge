package top.luotiany1.galfarm;


import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import net.minecraft.world.InteractionHand;

public final class Farm extends JavaPlugin implements Listener {

    public void onEnable() {
        getServer().getPluginManager().registerEvents(this,this);

    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void till(PlayerInteractEvent e) {
        if (e.getAction()!=Action.RIGHT_CLICK_BLOCK || e.getItem()==null || e.getHand()!=EquipmentSlot.HAND
                || e.useItemInHand()==Event.Result.DENY || e.getBlockFace()==BlockFace.DOWN
                || !Tag.ITEMS_HOES.isTagged(e.getItem().getType())) return;
        Player p=e.getPlayer();
        // 26.3 passes main-hand tool use to the shield before evaluating the hoe transformer.
        if (p.isSneaking() || p.getInventory().getItemInOffHand().getType()!=Material.SHIELD) return;
        Block b=e.getClickedBlock();
        if (b==null || !b.getRelative(BlockFace.UP).getType().isAir()
                || !b.getWorld().getWorldBorder().isInside(b.getLocation())
                || (p.getGameMode()!=GameMode.CREATIVE && p.getGameMode()!=GameMode.SURVIVAL)) return;
        Material from=b.getType();
        if (from!=Material.GRASS_BLOCK && from!=Material.DIRT && from!=Material.DIRT_PATH) return;
        var change=new EntityChangeBlockEvent(p,b,Material.FARMLAND.createBlockData());
        getServer().getPluginManager().callEvent(change);
        if (change.isCancelled() || b.getType()!=from) { e.setCancelled(true); return; }
        Material tool=e.getItem().getType();
        BlockState old=b.getState();
        b.setType(Material.FARMLAND,false);
        var place=new BlockPlaceEvent(b,old,b,e.getItem(),p,true,e.getHand());
        boolean ok=false;
        try {
            getServer().getPluginManager().callEvent(place);
            ok=!place.isCancelled() && place.canBuild() && b.getType()==Material.FARMLAND;
        } finally {
            e.setCancelled(true);
            if (!ok) old.update(true,false);
        }
        if (!ok) return;

        if (p.getGameMode()==GameMode.SURVIVAL) {
            var handle=((CraftPlayer)p).getHandle();
            var hand=e.getHand()==EquipmentSlot.HAND ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            handle.getItemInHand(hand).hurtAndBreak(1,handle,hand);
        }
        b.getWorld().playSound(b.getLocation(),Sound.ITEM_HOE_TILL,1,1);
        p.incrementStatistic(Statistic.USE_ITEM,tool);
    }
}
