package top.luotiany1.galhub;

import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.User;
import net.ess3.api.events.AfkStatusChangeEvent;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;

final class Afk implements Listener {
    private final Hub hub;
    private final Essentials essentials;
    private final Map<UUID, AfkPackets> packets = new HashMap<>();
    private final Map<UUID, Food> food = new HashMap<>();

    private static final class Food {
        int level;
        float saturation;
        Food(Player p) { level=p.getFoodLevel(); saturation=p.getSaturation(); }
        void preserve(Player p) {
            level=Math.max(level,p.getFoodLevel());
            saturation=Math.max(saturation,p.getSaturation());
            if(p.getFoodLevel()<level) p.setFoodLevel(level);
            if(p.getSaturation()<saturation) p.setSaturation(saturation);
            p.setExhaustion(0f);
        }
    }

    Afk(Hub hub) {
        this.hub=hub;
        essentials=(Essentials)Bukkit.getPluginManager().getPlugin("Essentials");
    }

    void start() {
        Bukkit.getPluginManager().registerEvents(this,hub);
        // 1.12.2 has no exhaustion event; its food snapshot is preserved below.
        try {
            Class<? extends Event> type=Class.forName("org.bukkit.event.entity.EntityExhaustionEvent").asSubclass(Event.class);
            Bukkit.getPluginManager().registerEvent(type,this,EventPriority.HIGHEST,(listener,event)->{
                try {
                    Object entity=event.getClass().getMethod("getEntity").invoke(event);
                    if(entity instanceof Player && active((Player)entity)) ((Cancellable)event).setCancelled(true);
                } catch(ReflectiveOperationException failure) {throw new EventException(failure);}
            },hub,true);
        } catch(ClassNotFoundException legacy) { }
        for(Player p:Bukkit.getOnlinePlayers()) attach(p);
        Bukkit.getScheduler().runTaskTimer(hub,()->{
            for(Player p:Bukkit.getOnlinePlayers()) sync(p);
        },1L,1L);
    }

    boolean active(Player p) { return essentials.isEnabled() && essentials.getUser(p).isAfk(); }

    private void attach(Player p) {
        try { packets.put(p.getUniqueId(),new AfkPackets(hub,p,()->wake(p))); }
        catch(ReflectiveOperationException | RuntimeException | LinkageError failure) {
            hub.getLogger().log(java.util.logging.Level.WARNING,"AFK movement filter unavailable for "+p.getName(),failure);
        }
        sync(p);
    }

    private void sync(Player p) {
        AfkPackets filter=packets.get(p.getUniqueId());
        if(active(p)) {
            food.computeIfAbsent(p.getUniqueId(),id->new Food(p)).preserve(p);
            if(filter!=null) filter.enable(p.getLocation());
        } else {
            food.remove(p.getUniqueId());
            if(filter!=null) filter.disable();
        }
    }

    private void wake(Player p) {
        if(!hub.isEnabled() || !p.isOnline()) return;
        User user=essentials.getUser(p);
        if(user.isAfk()) user.updateActivity(true,AfkStatusChangeEvent.Cause.MOVE);
        sync(p);
    }

    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void status(AfkStatusChangeEvent e) {
        Player p=e.getAffected().getBase();
        Bukkit.getScheduler().runTask(hub,()->{if(p.isOnline()) sync(p);});
    }
    @EventHandler public void join(PlayerJoinEvent e) { attach(e.getPlayer()); }
    @EventHandler public void quit(PlayerQuitEvent e) {
        AfkPackets filter=packets.remove(e.getPlayer().getUniqueId());
        if(filter!=null) filter.close();
        food.remove(e.getPlayer().getUniqueId());
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void damage(EntityDamageEvent e) {
        if(e.getEntity() instanceof Player && active((Player)e.getEntity())) e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void food(FoodLevelChangeEvent e) {
        if(e.getEntity() instanceof Player && active((Player)e.getEntity())
                && e.getFoodLevel()<((Player)e.getEntity()).getFoodLevel()) e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=true)
    public void move(PlayerMoveEvent e) {
        if(e instanceof PlayerTeleportEvent || e.getTo()==null || !active(e.getPlayer())) return;
        if(AfkPackets.moved(e.getFrom().getX(),e.getFrom().getY(),e.getFrom().getZ(),
                e.getTo().getX(),e.getTo().getY(),e.getTo().getZ())) wake(e.getPlayer());
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void teleport(PlayerTeleportEvent e) {
        AfkPackets filter=packets.get(e.getPlayer().getUniqueId());
        if(filter!=null) filter.reanchor(e.getTo());
    }
    void close() {
        for(AfkPackets filter:packets.values()) filter.close();
        packets.clear();food.clear();
    }
}
