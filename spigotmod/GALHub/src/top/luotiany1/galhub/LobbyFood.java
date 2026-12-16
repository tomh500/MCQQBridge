package top.luotiany1.galhub;

import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;

final class LobbyFood implements Listener {
    static void fill(Player p) {
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setExhaustion(0f);
    }
    @EventHandler public void join(PlayerJoinEvent e) { fill(e.getPlayer()); }
    @EventHandler public void spawn(PlayerRespawnEvent e) { fill(e.getPlayer()); }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void food(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player && e.getFoodLevel() < 20) {
            e.setCancelled(true);
            fill((Player)e.getEntity());
        }
    }
    @EventHandler public void damage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player && e.getCause() == EntityDamageEvent.DamageCause.STARVATION)
            e.setCancelled(true);
    }
}
