package top.luotiany1.killfeed;

import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.*;
import org.bukkit.boss.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import top.luotiany1.mcqq.crossplay.*;

public final class KillFeed extends JavaPlugin implements Listener {
    private static final List<String> OPTIONS = List.of("important","all","off","actionbar","chat","top");
    private static final List<String> LABELS = List.of("仅重要击杀","全部击杀","关闭广播","物品栏上方","聊天栏","屏幕顶部");
    private final Properties names = new Properties();
    private final Map<UUID,Notice> notices = new HashMap<>();
    private record Notice(BossBar bar, BukkitTask expiry) {}
    private Plugin protect;
    private Field global;
    private RegisteredListener original;
    private NamespacedKey mode, display;

    @Override public void onEnable() {
        mode = new NamespacedKey(this,"mode");
        display = new NamespacedKey(this,"display");
        protect = Bukkit.getPluginManager().getPlugin("LuoProtect");
        // LuoProtect 1.1 has no public API. Verify both hooks before detaching its broadcast.
        try (var reader = new InputStreamReader(getResource("names.properties"), StandardCharsets.UTF_8)) {
            names.load(reader);
            if (protect instanceof java.util.function.BooleanSupplier) {
                Bukkit.getPluginManager().registerEvents(this,this);
                getLogger().info("Using LuoProtect broadcast API, loaded " + names.size() + " names");
                return;
            }
            global = protect.getClass().getDeclaredField("killMessageEnabled");
            global.setAccessible(true);
            global.getBoolean(protect);
            var handlers = EntityDeathEvent.getHandlerList();
            var matches = Arrays.stream(handlers.getRegisteredListeners())
                .filter(r -> r.getPlugin() == protect && r.getListener() == protect).toList();
            if (matches.size() != 1) throw new IllegalStateException("Unexpected LuoProtect death handlers");
            Bukkit.getPluginManager().registerEvents(this,this);
            original = matches.getFirst();
            handlers.unregister(original);
            getLogger().info("LuoProtect broadcast replaced, loaded " + names.size() + " names");
        } catch (IOException | ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override public void onDisable() {
        notices.values().forEach(n -> n.bar.removeAll());
        notices.clear();
        if (original != null && protect.isEnabled()) EntityDeathEvent.getHandlerList().register(original);
    }

    private int setting(Player p, NamespacedKey key) {
        int fallback = key == mode ? 0 : 3;
        int value = p.getPersistentDataContainer().getOrDefault(key,PersistentDataType.INTEGER,fallback);
        return value >= fallback && value < fallback+3 ? value : fallback;
    }

    private String status(Player p) {
        return LABELS.get(setting(p,mode)) + " · " + LABELS.get(setting(p,display));
    }

    // Player data is authoritative on this server, including changes made while SQL was down.
    @EventHandler public void join(org.bukkit.event.player.PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (hasPreferences()) Sync.restore(this,p);
    }

    private boolean hasPreferences() {
        var master = Bukkit.getPluginManager().getPlugin("SpigotMaster");
        if (master == null || !master.isEnabled()) return false;
        try { master.getClass().getMethod("preferences"); return true; }
        catch (NoSuchMethodException oldVersion) { return false; }
    }

    private static class Sync {
        private static GalPreferences store() {
            return ((SpigotMaster)Bukkit.getPluginManager().getPlugin("SpigotMaster")).preferences();
        }
        static void save(KillFeed feed,Player p,NamespacedKey key) {
            store().put(p.getUniqueId(),"killfeed:" + key.getKey(),OPTIONS.get(feed.setting(p,key)))
                .exceptionally(error -> {
                    feed.getLogger().warning("Preference backup unavailable, retained player data");
                    return null;
                });
        }
        static void restore(KillFeed feed,Player p) {
            UUID id = p.getUniqueId();
            for (NamespacedKey key : List.of(feed.mode,feed.display)) {
                store().get(id,"killfeed:" + key.getKey()).thenAccept(value -> {
                    if (!feed.isEnabled()) return;
                    Bukkit.getScheduler().runTask(feed,() -> {
                        if (Bukkit.getPlayer(id) != p) return;
                        var data = p.getPersistentDataContainer();
                        if (data.has(key,PersistentDataType.INTEGER)) {
                            if (!OPTIONS.get(feed.setting(p,key)).equals(value)) save(feed,p,key);
                            return;
                        }
                        int index = value == null ? -1 : OPTIONS.indexOf(value);
                        if (index >= 0 && (index < 3) == (key == feed.mode))
                            data.set(key,PersistentDataType.INTEGER,index);
                    });
                });
            }
        }
    }

    private void select(Player p,int i) {
        if (!p.isOnline() || i < 0 || i >= OPTIONS.size()) return;
        p.getPersistentDataContainer().set(i < 3 ? mode : display,PersistentDataType.INTEGER,i);
        if (hasPreferences()) Sync.save(this,p,i < 3 ? mode : display);
        clear(p.getUniqueId());
        p.sendMessage("§a击杀广播 §f" + status(p));
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("请在游戏内设置个人击杀广播");
            return true;
        }
        Runnable help = () -> p.sendMessage("§6击杀广播 §f" + status(p)
            + "\n§7/kf important 仅玩家、命名生物和有主宠物  /kf all 全部  /kf off 关闭"
            + "\n§7/kf actionbar 物品栏上方  /kf chat 聊天栏  /kf top 屏幕顶部");
        if (args.length == 0 && Bukkit.getPluginManager().isPluginEnabled("SpigotMaster")) {
            Menu.open(p,this,help);
        } else if (args.length == 1 && OPTIONS.contains(args[0].toLowerCase(Locale.ROOT))) {
            select(p,OPTIONS.indexOf(args[0].toLowerCase(Locale.ROOT)));
        } else help.run();
        return true;
    }

    private static class Menu {
        static void open(Player p, KillFeed feed, Runnable help) {
            var master = (SpigotMaster) Bukkit.getPluginManager().getPlugin("SpigotMaster");
            var menu = new GalMenu("击杀广播",feed.status(p) + "\n重要击杀包括玩家、命名生物和有主宠物。前三项设置范围，后三项设置位置。",
                LABELS.stream().map(GalMenu.Button::new).toList());
            master.showMenu(p,menu,i -> {
                if(i == GalMenu.UNAVAILABLE) { help.run(); return; }
                if(i < 0 || i >= OPTIONS.size()) return;
                feed.select(p,i);
                var hub=Bukkit.getPluginManager().getPlugin("GALHub");
                if(hub!=null && hub.isEnabled()) try {
                    hub.getClass().getMethod("resumeMenu",Player.class,Runnable.class)
                        .invoke(hub,p,(Runnable)()->open(p,feed,help));
                } catch(ReflectiveOperationException unavailable) { help.run(); }
            },help);
        }
    }

    @Override public List<String> onTabComplete(CommandSender s,Command c,String l,String[] args) {
        return args.length == 1 ? OPTIONS.stream().filter(v -> v.startsWith(args[0])).toList() : List.of();
    }

    static boolean accepts(int mode, boolean important) {
        return mode == 1 || (mode == 0 && important);
    }

    static boolean validOwner(String id) {
        if (id == null || id.length() != 36) return false;
        try { return UUID.fromString(id).toString().equalsIgnoreCase(id); }
        catch (IllegalArgumentException invalid) { return false; }
    }

    private boolean ownedPet(LivingEntity victim) {
        if (victim instanceof Tameable pet) {
            AnimalTamer owner = pet.getOwner();
            return owner != null && owner.getUniqueId() != null;
        }
        if (!(victim instanceof Fox)) return false;
        var data = victim.getPersistentDataContainer();
        return data.getOrDefault(NamespacedKey.fromString("neteasepets:summoned_by_plugin"),PersistentDataType.BYTE,(byte)0) == 1
            && validOwner(data.get(NamespacedKey.fromString("neteasepets:fox_owner"),PersistentDataType.STRING));
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void death(EntityDeathEvent event) throws IllegalAccessException {
        LivingEntity victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || !protect.isEnabled()) return;
        if (!(protect instanceof java.util.function.BooleanSupplier api ?
                api.getAsBoolean() : global.getBoolean(protect))) return;
        String custom = victim.getCustomName();
        boolean named = custom != null && !custom.isBlank();
        boolean owned = ownedPet(victim);
        boolean important = victim instanceof Player || named || owned;
        String target = victim instanceof Player ? victim.getName()
            : names.getProperty(victim.getType().getTranslationKey(),victim.getName());
        if (named && !(victim instanceof Player)) target += "「" + ChatColor.stripColor(custom) + "」";
        if (owned) target = "宠物·" + target;
        var item = killer.getInventory().getItemInMainHand();
        String tool = item.getType().isAir() ? "徒手" : "使用" +
            (item.hasItemMeta() && item.getItemMeta().hasDisplayName()
                ? ChatColor.stripColor(item.getItemMeta().getDisplayName()) : names.getProperty(item.getType().getTranslationKey(),"手持物品"));
        String line = killer.getName() + " " + tool + " 击杀了 " + target;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!accepts(setting(p,mode),important)) continue;
            switch (setting(p,display)) {
                case 4 -> p.sendMessage("§7" + line);
                case 5 -> top(p,line);
                default -> p.spigot().sendMessage(ChatMessageType.ACTION_BAR,new TextComponent(line));
            }
        }
    }

    private void top(Player p,String line) {
        UUID id = p.getUniqueId();
        clear(id);
        BossBar bar = Bukkit.createBossBar(line,BarColor.WHITE,BarStyle.SOLID);
        bar.addPlayer(p);
        notices.put(id,new Notice(bar,Bukkit.getScheduler().runTaskLater(this,() -> clear(id),50)));
    }

    private void clear(UUID id) {
        Notice n = notices.remove(id);
        if (n != null) {
            n.expiry.cancel();
            n.bar.removeAll();
        }
    }

    @EventHandler public void quit(PlayerQuitEvent e) { clear(e.getPlayer().getUniqueId()); }
}

