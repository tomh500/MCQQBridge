package top.luotiany1.galhub.test;

import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.User;
import io.netty.channel.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.ess3.api.events.AfkStatusChangeEvent;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** Console-only probe for the existing loopback development server. */
public final class AfkRuntimeProbe extends JavaPlugin implements Listener {
    private Player player;
    private User user;
    private Plugin thirst;
    private Object hydration;
    private Channel channel;
    private final List<String> results=new ArrayList<>();
    private final AtomicInteger idlePassed=new AtomicInteger();
    private Object idle;
    private int dryDamage;
    private Throwable failure;

    public void onEnable() {getServer().getPluginManager().registerEvents(this,this);}
    static void check(boolean ok,String message) {if(!ok) throw new AssertionError(message);}
    static Object call(Object target,String name,Class<?>[] types,Object...args) throws Exception {
        Method method=target.getClass().getDeclaredMethod(name,types);method.setAccessible(true);
        return method.invoke(target,args);
    }
    static Object field(Object target,String name) throws Exception {
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);
    }
    void later(long delay,Checked action) {Bukkit.getScheduler().runTaskLater(this,()->{
        try {action.run();} catch(Throwable error) {finish(error);}
    },delay);}
    interface Checked {void run() throws Exception;}
    @EventHandler public void damage(EntityDamageEvent e) {
        if(e.getEntity()==player && e.getCause()==EntityDamageEvent.DamageCause.DRYOUT) dryDamage++;
    }
    @EventHandler(priority=EventPriority.MONITOR)
    public void movement(PlayerMoveEvent e) {
        if(e.getPlayer()==player) getLogger().info("probe move cancelled="+e.isCancelled()+" to="+e.getTo());
    }
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args) {
        if(sender!=Bukkit.getConsoleSender()) return true;
        try {
            check("127.0.0.1".equals(Bukkit.getIp()),"loopback development server required");
            player=Bukkit.getPlayerExact("QA_AfkProbe");check(player!=null,"QA_AfkProbe must be online");
            player.addAttachment(this,"galhub.open",true);
            player.addAttachment(this,"essentials.afk",true);
            player.setGameMode(GameMode.SURVIVAL);
            player.setAllowFlight(true);player.setFlying(true);
            Location clear=player.getLocation();
            clear.setY(player.getWorld().getHighestBlockYAt(clear)+8);
            player.teleport(clear);
            user=((Essentials)Bukkit.getPluginManager().getPlugin("Essentials")).getUser(player);
            user.setAfk(false,AfkStatusChangeEvent.Cause.COMMAND);
            thirst=Bukkit.getPluginManager().getPlugin("GALThirst");check(thirst.isEnabled(),"thirst enabled");
            hydration=call(thirst,"read",new Class<?>[]{Player.class},player);
            results.add("Master ready callbacks="+((List<?>)field(field(thirst,"api"),"ready")).size());
            player.getPersistentDataContainer().remove(new NamespacedKey("galthirst","disabled"));
            player.setHealth(20);player.setFoodLevel(16);player.setSaturation(4f);
            Bukkit.dispatchCommand(player,"cd");
            later(5,()->{
                boolean button=false;
                for(ItemStack item:player.getOpenInventory().getTopInventory().getContents())
                    if(item!=null && item.hasItemMeta() && item.getItemMeta().getDisplayName().contains("进入挂机")) button=true;
                check(button,"AFK menu button");results.add("menu AFK button visible with essentials.afk permission");
                player.closeInventory();
                check(Bukkit.dispatchCommand(player,"essentials:afk"),"Essentials command");
                later(5,this::protectedState);
            });
        } catch(Throwable error) {finish(error);}
        return true;
    }
    void protectedState() throws Exception {
        check(user.isAfk(),"command entered Essentials AFK");
        Plugin hub=Bukkit.getPluginManager().getPlugin("GALHub");
        Object afk=field(hub,"afk");
        Map<?,?> filters=(Map<?,?>)field(afk,"packets");
        Object filter=filters.get(player.getUniqueId());check(filter!=null,"packet filter installed");
        check(field(filter,"anchor")!=null,"packet filtering active");
        channel=(Channel)field(filter,"channel");
        player.setNoDamageTicks(0);double health=player.getHealth();player.damage(2);
        check(player.getHealth()==health,"AFK damage immune");
        FoodLevelChangeEvent food=new FoodLevelChangeEvent(player,10);Bukkit.getPluginManager().callEvent(food);
        check(food.isCancelled(),"AFK food loss cancelled");
        EntityExhaustionEvent exhaustion=new EntityExhaustionEvent(player,EntityExhaustionEvent.ExhaustionReason.UNKNOWN,4);
        Bukkit.getPluginManager().callEvent(exhaustion);check(exhaustion.isCancelled(),"AFK exhaustion cancelled");
        Class<?> state=hydration.getClass();Constructor<?> ctor=state.getDeclaredConstructor(int.class,int.class,int.class);ctor.setAccessible(true);
        Object empty=ctor.newInstance(0,0,0);call(thirst,"write",new Class<?>[]{Player.class,state},player,empty);
        call(thirst,"exhaust",new Class<?>[]{Player.class,double.class},player,100.0);
        call(thirst,"tick",new Class<?>[0]);
        check(empty.equals(call(thirst,"read",new Class<?>[]{Player.class},player)),"AFK water frozen");
        check(player.getHealth()==health,"AFK dry-out damage frozen");
        player.setFoodLevel(12);player.setSaturation(0);player.setExhaustion(3f);
        idle=Class.forName("net.minecraft.network.protocol.game.ServerboundMovePlayerPacket$StatusOnly")
                .getConstructor(boolean.class,boolean.class).newInstance(true,false);
        channel.pipeline().addAfter("galhub_afk","afk_probe_count",new ChannelInboundHandlerAdapter(){
            public void channelRead(ChannelHandlerContext ctx,Object packet) {
                if(packet==idle) idlePassed.incrementAndGet();ctx.fireChannelRead(packet);
            }
        });
        channel.eventLoop().execute(()->channel.pipeline().fireChannelRead(idle));
        later(8,()->{
            check(player.getFoodLevel()==16 && player.getSaturation()==4f,"food and saturation preserved");
            check(player.getExhaustion()==0f,"exhaustion preserved");
            check(idlePassed.get()==0 && user.isAfk(),"idle C03 dropped without leaving AFK");
            results.add("AFK immune to damage, food/exhaustion/water loss; stationary C03 dropped");
            Location at=player.getLocation();
            Object listener=field(filter,"listener");
            getLogger().info("move preflight awaiting="+field(listener,"awaitingPositionFromClient")
                    +" loaded="+listener.getClass().getMethod("hasClientLoaded").invoke(listener));
            Object move=Class.forName("net.minecraft.network.protocol.game.ServerboundMovePlayerPacket$Pos")
                    .getConstructor(double.class,double.class,double.class,boolean.class,boolean.class)
                    .newInstance(at.getX()+0.3,at.getY(),at.getZ(),true,false);
            channel.eventLoop().execute(()->channel.pipeline().fireChannelRead(move));
            later(8,()->{
                check(!user.isAfk(),"first small movement cancels Essentials AFK");
                check(field(filter,"anchor")==null,"movement processing restored");
                check(Math.abs(player.getLocation().getX()-at.getX()-0.3)<0.01,"first movement delivered: from "+at+" to "+player.getLocation());
                idlePassed.set(0);channel.eventLoop().execute(()->channel.pipeline().fireChannelRead(idle));
                later(5,()->{
                    check(idlePassed.get()==1,"C03 passes after wake");
                    results.add("first movement cancels Essentials AFK before native handling; subsequent C03 passes");
                    user.setAfk(true,AfkStatusChangeEvent.Cause.COMMAND);
                    later(5,this::inputWake);
                });
            });
        });
    }
    void inputWake() throws Exception {
        Class<?> input=Class.forName("net.minecraft.world.entity.player.Input");
        Object keys=input.getConstructor(boolean.class,boolean.class,boolean.class,boolean.class,boolean.class,boolean.class,boolean.class)
                .newInstance(true,false,false,false,false,false,false);
        Object packet=Class.forName("net.minecraft.network.protocol.game.ServerboundPlayerInputPacket").getConstructor(input).newInstance(keys);
        channel.eventLoop().execute(()->channel.pipeline().fireChannelRead(packet));
        later(8,()->{
            check(!user.isAfk(),"movement key cancels AFK even without displacement");
            results.add("movement input cancels AFK without needing displacement");
            check(Bukkit.dispatchCommand(player,"essentials:afk"),"manual enter");
            later(3,()->{
                check(user.isAfk(),"manual AFK entered");
                Bukkit.dispatchCommand(player,"essentials:afk");
                later(3,()->{
                    check(!user.isAfk(),"manual AFK exit");
                    Class<?> state=hydration.getClass();
                    Constructor<?> ctor=state.getDeclaredConstructor(int.class,int.class,int.class);ctor.setAccessible(true);
                    call(thirst,"write",new Class<?>[]{Player.class,state},player,ctor.newInstance(0,0,0));
                    dryDamage=0;
                    int oldTicks=player.getTicksLived();
                    for(int ticks=0;ticks<200;ticks+=20) {
                        player.setTicksLived(2000+ticks);player.setHealth(20);player.setNoDamageTicks(0);
                        call(thirst,"tick",new Class<?>[0]);
                    }
                    player.setTicksLived(oldTicks);check(dryDamage==1,"one dry-out hit per 200 ticks, got "+dryDamage);
                    results.add("manual AFK exit; dry-out damage exactly once per 200 ticks");
                    finish(null);
                });
            });
        });
    }
    void finish(Throwable error) {
        if(error!=null) {failure=error;getLogger().log(java.util.logging.Level.SEVERE,"AFK probe failed",error);}
        try {
            if(channel!=null && channel.pipeline().get("afk_probe_count")!=null) channel.pipeline().remove("afk_probe_count");
            if(player!=null && player.isOnline()) {
                user.setAfk(false,AfkStatusChangeEvent.Cause.COMMAND);
                if(hydration!=null) call(thirst,"write",new Class<?>[]{Player.class,hydration.getClass()},player,hydration);
            }
            Path out=Paths.get("../../_work/reports/thirst-afk-20270102/probe.txt");Files.createDirectories(out.getParent());
            Files.write(out,((failure==null?"PASS":"FAIL: "+failure)+"\n"+String.join("\n",results)+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            getLogger().info(failure==null?"PASS AFK runtime probe":"FAIL AFK runtime probe");
        } catch(Exception cleanup) {getLogger().log(java.util.logging.Level.SEVERE,"Probe cleanup failed",cleanup);}
    }
}
