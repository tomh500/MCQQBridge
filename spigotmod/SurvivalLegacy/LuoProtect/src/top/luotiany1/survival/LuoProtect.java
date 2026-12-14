package top.luotiany1.survival;

import java.util.*;
import java.util.function.BooleanSupplier;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Shared with GALKillFeed via the JDK interface, no private field or listener mutation. */
public final class LuoProtect extends JavaPlugin implements Listener, BooleanSupplier {
    private final Map<String,String> labels = Map.of("named","命名实体保护","pets","宠物保护",
        "player","玩家保护","shoot","全服击杀提示");
    private final Set<String> enabled = new HashSet<>(labels.keySet());

    @Override public void onEnable() {
        getServer().getPluginManager().registerEvents(this,this);
    }
    @Override public boolean getAsBoolean() { return isEnabled() && enabled.contains("shoot"); }

    @Override public boolean onCommand(CommandSender sender, Command cmd,String alias,String[] args) {
        if (args.length!=1) return false;
        String key=args[0].toLowerCase(Locale.ROOT);
        if (!labels.containsKey(key)) return false;
        if (!enabled.remove(key)) enabled.add(key);
        sender.sendMessage(labels.get(key)+(enabled.contains(key)?"已开启":"已关闭"));
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String l,String[] args) {
        return args.length==1?labels.keySet().stream().filter(k->k.startsWith(args[0])).sorted().toList():List.of();
    }

    @EventHandler(ignoreCancelled=true)
    public void protect(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player actor)) return;
        Entity victim=e.getEntity();
        String reason=null;
        if (enabled.contains("pets") && victim instanceof Tameable pet && pet.isTamed() && pet.getOwner()!=null)
            reason="宠物";
        else if (enabled.contains("player") && victim instanceof Player) reason="其他玩家";
        else if (enabled.contains("named") && victim.getCustomName()!=null) reason="命名实体";
        if (reason==null) return;
        e.setCancelled(true);
        actor.sendMessage("§c当前禁止伤害"+reason+"。");
    }
}
