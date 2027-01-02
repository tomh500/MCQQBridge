package top.luotiany1.feedback;

import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.adventure.*;
import com.earth2me.essentials.libs.kyori.adventure.text.Component;
import com.earth2me.essentials.libs.kyori.adventure.text.serializer.bungeecord.BungeeComponentSerializer;
import java.lang.reflect.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class Feedback extends JavaPlugin {
    private Essentials ess;
    private Field field;
    private AdventureFacet original, adapter;

    public void onEnable() {
        ess=(Essentials)getServer().getPluginManager().getPlugin("Essentials");
        try {
            field=Essentials.class.getDeclaredField("adventureFacet");
            field.setAccessible(true);
            install();
            // Essentials recreates the facet when its own configuration reloads.
            getServer().getScheduler().runTaskTimer(this,this::install,100,100);
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
    }

    private void install() {
        if (!ess.isEnabled() || ess.getAdventureFacet()==adapter) return;
        AdventureFacet delegate=ess.getAdventureFacet();
        if (!(delegate instanceof SpigotAdventureFacet)) return;
        AdventureFacet next=(AdventureFacet) Proxy.newProxyInstance(AdventureFacet.class.getClassLoader(),
            new Class<?>[]{AdventureFacet.class},(proxy,method,args)->{
                if (method.getName().equals("send") && args.length==2) {
                    deliver(delegate,(CommandSender)args[0],(ComponentHolder)args[1]);
                    return null;
                }
                try { return method.invoke(delegate,args); }
                catch (InvocationTargetException ex) { throw ex.getCause(); }
            });
        set(next);
        original=delegate;
        adapter=next;
        getLogger().info("Essentials direct Spigot feedback enabled");
    }

    private void deliver(AdventureFacet delegate,CommandSender sender,ComponentHolder holder) {
        if (sender instanceof Player player) {
            try {
                player.spigot().sendMessage(BungeeComponentSerializer.get().serialize((Component)holder.getComponent()));
                return;
            } catch (LinkageError | RuntimeException unsupported) {
                // Some 26.x component types cannot be represented by the Bungee serializer.
            }
        }
        sender.sendMessage(delegate.adventureToLegacy(holder));
    }

    private void set(AdventureFacet value) {
        try {
            field.set(ess,value);
            AdventureUtil.setAdventureFacet(value);
        } catch (IllegalAccessException ex) { throw new IllegalStateException(ex); }
    }

    public void onDisable() {
        if (adapter!=null && ess.getAdventureFacet()==adapter) set(original);
    }
}
