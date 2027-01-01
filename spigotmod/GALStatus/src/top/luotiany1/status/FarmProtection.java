package top.luotiany1.status;

import java.util.function.BooleanSupplier;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEvent;

/** Keeps lobby farmland intact while AntiBuild permits planting and harvesting. */
public final class FarmProtection implements Listener {
 private final BooleanSupplier enabled;
 public FarmProtection(BooleanSupplier enabled){this.enabled=enabled;}
 private boolean protectedSoil(Block block){return enabled.getAsBoolean()&&block!=null&&block.getType()==Material.SOIL;}
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void step(PlayerInteractEvent e){if(e.getAction()==Action.PHYSICAL&&protectedSoil(e.getClickedBlock()))e.setCancelled(true);}
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void dig(BlockBreakEvent e){if(protectedSoil(e.getBlock()))e.setCancelled(true);}
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void dry(BlockFadeEvent e){if(protectedSoil(e.getBlock()))e.setCancelled(true);}
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void entityChange(EntityChangeBlockEvent e){if(protectedSoil(e.getBlock()))e.setCancelled(true);}
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void entityExplosion(EntityExplodeEvent e){if(enabled.getAsBoolean())e.blockList().removeIf(this::protectedSoil);}
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void blockExplosion(BlockExplodeEvent e){if(enabled.getAsBoolean())e.blockList().removeIf(this::protectedSoil);}
}
