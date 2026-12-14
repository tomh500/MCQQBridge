package top.luotiany1.survival;

import java.util.*;
import net.md_5.bungee.api.chat.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** All transitions are serialized by the Spigot server thread. */
public final class LuoTP extends JavaPlugin implements Listener {
    private static final class Request {
        final UUID token=UUID.randomUUID();
        final Player from,to;
        final boolean invite;
        BukkitTask timer;
        Request(Player from,Player to,boolean invite) {this.from=from;this.to=to;this.invite=invite;}
    }
    private final Map<UUID,Request> pending = new HashMap<>();
    private int seconds;
    @Override public void onEnable() {
        saveDefaultConfig();
        seconds=Math.clamp(getConfig().getInt("timeout",getConfig().getInt("requestTimeout",30)),1,600);
        Bukkit.getPluginManager().registerEvents(this,this);
    }
    @Override public void onDisable() { pending.clear(); }

    private void clear(Request r) {
        pending.remove(r.from.getUniqueId(),r);
        pending.remove(r.to.getUniqueId(),r);
        r.timer.cancel();
    }
    public String pendingToken(Player p,boolean outgoing) {
        Request r=pending.get(p.getUniqueId());
        if (r==null || (outgoing?r.from:r.to)!=p) return null;
        return r.token.toString();
    }
    private void end(Request r,String message) {
        clear(r);
        if (r.from.isOnline()) r.from.sendMessage(message);
        if (r.to.isOnline()) r.to.sendMessage(message);
    }
    @EventHandler public void quit(PlayerQuitEvent e) {
        Request r=pending.get(e.getPlayer().getUniqueId());
        if (r!=null) end(r,"§7对方离线，传送请求已失效。");
    }
    private TextComponent action(String text,String command,Request r) {
        TextComponent part=new TextComponent(text);
        part.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/luotp:tpab "+command+" "+r.token));
        return part;
    }
    private void send(Player from,Player to,boolean invite) {
        if (to==null || !from.canSee(to) || !to.canSee(from)) {from.sendMessage("未找到在线玩家。");return;}
        if (from==to) {from.sendMessage("不能向自己发送请求。");return;}
        if (pending.containsKey(from.getUniqueId()) || pending.containsKey(to.getUniqueId())) {
            from.sendMessage("你或对方还有未处理的请求。");return;
        }
        Request r=new Request(from,to,invite);
        pending.put(from.getUniqueId(),r);
        pending.put(to.getUniqueId(),r);
        r.timer=Bukkit.getScheduler().runTaskLater(this,()->end(r,"§7传送请求已过期。"),seconds*20L);
        from.sendMessage("已向 "+to.getName()+" 发出请求，可用 /tpab cancel 撤回。");
        to.sendMessage("§b"+from.getName()+(invite?" 邀请你传送到对方身边。":" 请求传送到你身边。")+" §7"+seconds+" 秒内有效。");
        to.spigot().sendMessage(action("§a[同意] ","agree",r),action("§c[拒绝] ","deny",r),
            action("§e[拒绝并分享坐标…]","share",r));
        to.sendMessage("§7可在 /cd → 传送与家 处理请求，或用 /tpab agree、/tpab deny。");
    }

    private void handle(Player p,String[] args) {
        Request r=pending.get(p.getUniqueId());
        String operation=args[0].toLowerCase(Locale.ROOT);
        if (r==null || (operation.equals("cancel")?r.from:r.to)!=p ||
            (args.length==2 && !r.token.toString().equals(args[1]))) {
            p.sendMessage("没有匹配的有效请求。"); return;
        }
        if (!r.from.isOnline() || !r.to.isOnline() || !r.from.canSee(r.to) || !r.to.canSee(r.from)) {
            end(r,"请求已失效。");return;
        }
        switch(operation) {
            case "cancel" -> end(r,"已撤回传送请求。");
            case "deny" -> end(r,"已拒绝传送请求。");
            case "share" -> p.spigot().sendMessage(action("§e[确认拒绝并将当前坐标发给 "+r.from.getName()+"]","location",r));
            case "location" -> {
                Location l=p.getLocation();
                clear(r);
                r.from.sendMessage(String.format(Locale.ROOT,"%s 拒绝了传送并分享了坐标 %s (%.1f, %.1f, %.1f)",
                    p.getName(),l.getWorld().getName(),l.getX(),l.getY(),l.getZ()));
                p.sendMessage("已拒绝请求，并向 "+r.from.getName()+" 分享了当前位置。");
            }
            case "agree" -> {
                Player mover=r.invite?r.to:r.from, destination=r.invite?r.from:r.to;
                clear(r);
                String result=mover.teleport(destination.getLocation()) ?
                    mover.getName()+" 已传送到 "+destination.getName()+" 身边。":"传送未成功，请检查当前状态。";
                r.from.sendMessage(result);
                r.to.sendMessage(result);
            }
            default -> p.sendMessage("/tpab agree | deny | location | cancel");
        }
    }
    @Override public boolean onCommand(CommandSender s,Command cmd,String label,String[] args) {
        if (!(s instanceof Player p)) {s.sendMessage("请在游戏中操作。");return true;}
        if (cmd.getName().equals("tpab")) {
            if (args.length<1 || args.length>2) return false;
            handle(p,args);
        } else {
            if (args.length!=1) return false;
            send(p,Bukkit.getPlayerExact(args[0]),cmd.getName().equals("tpb"));
        }
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String alias,String[] args) {
        if (args.length!=1 || !(s instanceof Player p)) return List.of();
        if (c.getName().equals("tpab")) return List.of("agree","deny","location","cancel");
        return Bukkit.getOnlinePlayers().stream().filter(t->t!=p && p.canSee(t)).map(Player::getName)
            .filter(name->name.regionMatches(true,0,args[0],0,args[0].length())).sorted().toList();
    }
}
