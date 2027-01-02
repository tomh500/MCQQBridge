package top.luotiany1.galhub;

import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import static org.bukkit.Material.*;
import static top.luotiany1.galhub.Menus.Page;

public final class Hub extends JavaPlugin implements Listener {
    private Afk afk;
    private final Map<UUID,Object> tokens=new HashMap<>();
    private final Menus menus=new Menus(this);
    private final Map<UUID,Preference> preferences=new HashMap<>();
    private final Map<UUID,Integer> chatModes=new HashMap<>();
    private final Map<UUID,ChatRequest> chatRequests=new HashMap<>();
    private final Map<UUID,Boolean> mcGroup=new HashMap<>();
    private int nextChatRequest;
    private static final class ChatRequest {
        final int id; final Object token; final boolean render;
        ChatRequest(int id,Object token,boolean render){this.id=id;this.token=token;this.render=render;}
    }
    private void requestChat(Player p,int operation,boolean render) {
        if(!connected(p)) return;
        // Old proxies echo this opaque ID and only return the receive mode.
        ChatRequest request=new ChatRequest(++nextChatRequest | Integer.MIN_VALUE,render?begin(p):null,render);
        chatRequests.put(p.getUniqueId(),request);
        byte[] data=java.nio.ByteBuffer.allocate(5).put((byte)operation).putInt(request.id).array();
        p.sendPluginMessage(this,"mcqq:chatprefs",data);
        Bukkit.getScheduler().runTaskLater(this,()->{
            if(!chatRequests.remove(p.getUniqueId(),request)) return;
            chatModes.remove(p.getUniqueId());mcGroup.remove(p.getUniqueId());
            if(request.render && consume(p,request.token)) renderSettings(p);
        },40L);
    }
    private Command saidMc() {
        Plugin bridge=getServer().getPluginManager().getPlugin("MCQQSpigot");
        if(bridge==null || !bridge.isEnabled()) return null;
        try {
            CommandMap map=(CommandMap)getServer().getClass().getMethod("getCommandMap").invoke(getServer());
            Command command=map.getCommand("mcqqsaid:saidmc");
            return command!=null && command.getClass().getClassLoader()==bridge.getClass().getClassLoader()?command:null;
        } catch (ReflectiveOperationException ex) {return null;}
    }
    private void chatReply(String channel,Player p,byte[] data) {
        if(data.length>1 && data[0]==4) {
            Command command=saidMc();
            if(command==null) {p.sendMessage("§c/saidmc 暂不可用，消息未发送。");return;}
            String text=new String(data,1,data.length-1,java.nio.charset.StandardCharsets.UTF_8);
            if(Rules.mcGroupText(text)) command.execute(p,"saidmc",new String[]{text});
            return;
        }
        if((data.length!=6 && data.length!=7) || data[0]!=2 || data[5]<0 || data[5]>3) return;
        ChatRequest request=chatRequests.get(p.getUniqueId());
        if(request==null || request.id!=java.nio.ByteBuffer.wrap(data,1,4).getInt()) return;
        if(data.length==7) mcGroup.put(p.getUniqueId(),data[6]==1);
        else mcGroup.remove(p.getUniqueId());
        chatRequests.remove(p.getUniqueId());chatModes.put(p.getUniqueId(),(int)data[5]);
        if(request.render && consume(p,request.token)) renderSettings(p);
    }
    private String chatLabel(Player p) {
        Integer mode=chatModes.get(p.getUniqueId());
        return "聊天接收 · "+(mode==null?"暂不可用":Rules.CHAT_MODES[mode]);
    }
    private static final class Preference { boolean reopen; int revision; Preference(boolean value){reopen=value;} }

    @Override public void onEnable() {
        saveDefaultConfig();
        getServer().getMessenger().registerOutgoingPluginChannel(this,"mcqq:chatprefs");
        getServer().getMessenger().registerIncomingPluginChannel(this,"mcqq:chatprefs",this::chatReply);
        getServer().getMessenger().registerOutgoingPluginChannel(this,"BungeeCord");
        getServer().getPluginManager().registerEvents(this,this);
        getServer().getPluginManager().registerEvents(menus,this);
        if(enabled("Essentials")) {afk=new Afk(this);afk.start();}
        for(Player player:Bukkit.getOnlinePlayers()) loadPreference(player);
        if (getConfig().getBoolean("lobby-no-hunger", false)) {
            getServer().getPluginManager().registerEvents(new LobbyFood(),this);
            for (Player player:Bukkit.getOnlinePlayers()) LobbyFood.fill(player);
        }
    }

    @Override public void onDisable() {
        if(afk!=null) afk.close();
        tokens.clear();chatRequests.clear();chatModes.clear();mcGroup.clear();
        getServer().getMessenger().unregisterOutgoingPluginChannel(this,"BungeeCord");
    }

    boolean enabled(String name) { return Bukkit.getPluginManager().isPluginEnabled(name); }
    boolean connected(Player p) {
        return isEnabled() && p.isOnline() && Bukkit.getPlayer(p.getUniqueId())==p && p.hasPermission("galhub.open");
    }
    Object begin(Player p) {
        Object token=new Object();
        tokens.put(p.getUniqueId(),token);
        return token;
    }
    boolean consume(Player p,Object token) {
        return connected(p) && tokens.remove(p.getUniqueId(),token);
    }
    boolean ownsMenu(Player p,Object token) {return connected(p) && tokens.get(p.getUniqueId())==token;}
    void closeMenu(Player p,Object token) {tokens.remove(p.getUniqueId(),token);}

    @EventHandler public void quit(PlayerQuitEvent e) {
        mcGroup.remove(e.getPlayer().getUniqueId());
        tokens.remove(e.getPlayer().getUniqueId());preferences.remove(e.getPlayer().getUniqueId());chatModes.remove(e.getPlayer().getUniqueId());chatRequests.remove(e.getPlayer().getUniqueId());
    }
    @EventHandler public void join(org.bukkit.event.player.PlayerJoinEvent e) {loadPreference(e.getPlayer());}
    private Plugin master() {
        Plugin p=Bukkit.getPluginManager().getPlugin("SpigotMaster");
        return p!=null?p:Bukkit.getPluginManager().getPlugin("SpigotMasterGAL");
    }
    private void loadPreference(Player player) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (connected(player) && saidMc()!=null && player.hasPermission("mcqq.said"))
                player.sendPluginMessage(this,"mcqq:chatprefs",new byte[]{5});
        }, 5L);
        UUID id=player.getUniqueId();
        Preference value=new Preference(localReopen(player));preferences.put(id,value);
        try {
            Plugin master=master();if(master==null || !master.isEnabled()) return;
            Object store=master.getClass().getMethod("preferences").invoke(master);
            @SuppressWarnings("unchecked") java.util.concurrent.CompletableFuture<String> result=
                    (java.util.concurrent.CompletableFuture<String>)store.getClass().getMethod("get",UUID.class,String.class)
                    .invoke(store,id,"galhub:reopen");
            result.thenAccept(raw->{if(isEnabled()) Bukkit.getScheduler().runTask(this,()->{
                if(player.isOnline() && preferences.get(id)==value && value.revision==0
                        && ("true".equals(raw)||"false".equals(raw))) value.reopen=Boolean.parseBoolean(raw);
            });});
        }catch(ReflectiveOperationException unavailable) {/* Older Masters retain the local preference. */}
    }
    private void savePreference(Player player,boolean next) {
        Preference pref=preferences.computeIfAbsent(player.getUniqueId(),id->new Preference(next));
        pref.reopen=next;pref.revision++;
        getConfig().set("players."+player.getUniqueId()+".reopen",next);saveConfig();
        try {
            Plugin master=master();if(master==null || !master.isEnabled()) return;
            Object store=master.getClass().getMethod("preferences").invoke(master);
            java.util.concurrent.CompletableFuture<?> result=(java.util.concurrent.CompletableFuture<?>)store.getClass()
                    .getMethod("put",UUID.class,String.class,String.class).invoke(store,player.getUniqueId(),"galhub:reopen",Boolean.toString(next));
            result.exceptionally(error->{getLogger().warning("Shared menu preference unavailable; local setting retained");return null;});
        }catch(ReflectiveOperationException unavailable) {/* The setting is saved locally. */}
    }

    @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=true)
    public void normalizeMenu(PlayerCommandPreprocessEvent event) {
        String line=Rules.normalizeMenu(event.getMessage());
        String old=event.getMessage().trim();
        if(enabled("BedWars1058")) {
            String route=Rules.bwRoute(old.startsWith("/")?old.substring(1):old);
            if(route!=null) line="/cd "+route;
        }
        if (!line.equals(event.getMessage())) event.setMessage(line);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void legacyNavigation(PlayerCommandPreprocessEvent event) {
        String raw=event.getMessage().trim();
        String route=null;
        if(raw.equalsIgnoreCase("/menu") || raw.equalsIgnoreCase("/lobbymenu")) route="";
        else if(enabled("BedWars1058")) route=Rules.bwRoute(raw.startsWith("/")?raw.substring(1):raw);
        if(route==null) return;
        event.setCancelled(true);
        String target=route;
        Bukkit.getScheduler().runTask(this,()->{
            Player p=event.getPlayer();if(!connected(p))return;
            p.closeInventory();if(target.isEmpty())home(p);else navigate(p,target);
        });
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void compass(org.bukkit.event.player.PlayerInteractEvent event) {
        if(!getConfig().getBoolean("navigation.compass-menu",false)
                || event.getHand()!=org.bukkit.inventory.EquipmentSlot.HAND
                || !event.getAction().name().startsWith("RIGHT_CLICK")
                || event.getItem()==null || event.getItem().getType()!=COMPASS) return;
        event.setCancelled(true);
        Bukkit.getScheduler().runTask(this,()->home(event.getPlayer()));
    }

    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true)
    public void bareRequest(PlayerCommandPreprocessEvent event) {
        String command=event.getMessage().trim();
        if (!Rules.bareRequest(command) || !enabled("LuoTP") || !connected(event.getPlayer())) return;
        event.setCancelled(true);
        request(event.getPlayer(),true,"/tpb".equalsIgnoreCase(command));
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String route=Rules.bwRoute(label.substring(label.lastIndexOf(':')+1));
        if (!(sender instanceof Player)) sender.sendMessage("请在游戏中使用 /cd");
        else if(route!=null && args.length==0) navigate((Player)sender,route);
        else if(args.length==0) home((Player)sender);
        else navigate((Player)sender,String.join(" ",args));
        return true;
    }

    void navigate(Player p,String route) {
        if(!connected(p)) return;
        p.closeInventory();
        if(route.equalsIgnoreCase("settings")) settings(p);
        else if(route.equalsIgnoreCase("servers")) servers(p);
        else if(route.equalsIgnoreCase("axiom-zero")) axiom(p);
        else if(enabled("BedWars1058")) {
            if(route.equals("bedwars")) bedwars(p);
            else if(route.startsWith("bedwars ")) new BedWarsNavigation(this).rooms(p,route.substring(8));
            else if(route.equals("shop")) new BedWarsNavigation(this).shop(p);
            else if(route.equals("collectibles")) new BedWarsNavigation(this).collectibles(p);
            else if(route.equals("sign")) show(p,new Page("每日签到","当前没有可领取的签到奖励，请稍后再来。")
                    .back(()->home(p)));
            else if(route.equals("rewards")) show(p,new Page("起床战争 · 成长奖励","按现有等级和权限领取；奖励界面会重新检查条件")
                    .add("查看成长奖励",NETHER_STAR,()->run(p,"DeluxeMenus","dm open quests"))
                    .back(()->home(p)));
            else home(p);
        } else home(p);
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command cmd, String label, String[] args) {
        return Collections.emptyList();
    }

    void prompt(Player p,String title,String hint,Consumer<String> accept,Runnable cancel) {
        if (!connected(p)) return;
        Plugin input=Bukkit.getPluginManager().getPlugin("GALInput");
        Object token=begin(p);
        if (input!=null && input.isEnabled()) {
            try {
                Consumer<String> reply=raw -> Bukkit.getScheduler().runTask(this,()-> {
                    if (!consume(p,token)) return;
                    if (raw==null) cancel.run();
                    else accept.accept(raw.trim());
                });
                input.getClass().getMethod("prompt",Player.class,String.class,String.class,Consumer.class)
                    .invoke(input,p,title,hint,reply);
                return;
            } catch (ReflectiveOperationException unavailable) {
                getLogger().warning("GALInput prompt not available: "+unavailable.getClass().getSimpleName());
            }
        }
        tokens.remove(p.getUniqueId(),token);
        p.sendMessage("§e输入暂不可用，请使用原命令。");
    }

    void run(Player p,String plugin,String command) {
        if (!connected(p) || !enabled(plugin)) return;
        if (!p.performCommand(command)) p.sendMessage("§e此功能暂不可用，请检查命令权限或联系管理员。");
    }

    private boolean localReopen(Player p) {
        return getConfig().getBoolean("players."+p.getUniqueId()+".reopen",
                getConfig().getBoolean("menu.reopen-after-action",true));
    }
    public boolean shouldReopen(Player p) {
        Preference value=preferences.get(p.getUniqueId());return value==null?localReopen(p):value.reopen;
    }
    private boolean reopen(Player p) {return shouldReopen(p);}
    public void resumeMenu(Player p,Runnable render) {resume(p,render);}

    // Only terminal actions opt in. Navigation, prompts and external menus own their UI.
    void resume(Player p,Runnable render) {
        if (!connected(p) || !reopen(p) || tokens.containsKey(p.getUniqueId())) return;
        Object token=begin(p);
        Bukkit.getScheduler().runTaskLater(this,()->{
            if (consume(p,token) && !p.isDead() && reopen(p)
                    && (p.getOpenInventory().getType()==org.bukkit.event.inventory.InventoryType.CRAFTING || p.getOpenInventory().getType()==org.bukkit.event.inventory.InventoryType.CREATIVE))
                render.run();
        },2L);
    }

    private void action(Player p,String plugin,String command,Runnable render) {
        run(p,plugin,command);
        resume(p,render);
    }

    private void home(Player p) {
        Page page=new Page("Gal SMP · 主菜单","圣旮旯群组服 · 选择服务或玩法");
        if (p.hasPermission("galhub.switch")) page.add("切换服务器",COMPASS,()->servers(p));
        if (enabled("EssentialsSpawn") && p.hasPermission("essentials.spawn"))
            page.add("返回出生点",NETHER_STAR,()->action(p,"EssentialsSpawn","spawn",()->home(p)));
        if (enabled("Essentials") && p.hasPermission("essentials.mail"))
            page.add("我的邮箱",BOOK,()->new Mail(this,p).open());
        if (enabled("LuoTP") || enabled("Essentials"))
            page.add("传送与家",ENDER_PEARL,()->travel(p));
        if (enabled("Minigames") && p.hasPermission("minigames.play"))
            page.add("每日小游戏",TNT,()->run(p,"Minigames","minigames:mg menu"));
        if (enabled("Minigames") && p.hasPermission("minigames.manage"))
            page.add("小游戏管理",REDSTONE_COMPARATOR,()->run(p,"Minigames","minigames:mg admin"));
        if (enabled("BedWars1058")) page.add("起床战争",IRON_SWORD,()->bedwars(p));
        if (enabled("NeteasePets")) page.add("狐狸伙伴",BONE,()->run(p,"NeteasePets","neteasepets:npets menu"));
        page.add("模组玩法",CHEST,()->mods(p));
        if (touch(p)) page.add(combatLabel(p),DIAMOND_SWORD,()->combatPage(p));
        page.add("显示设置",PAPER,()->settings(p));
        if(enabled("Essentials") && p.hasPermission("essentials.afk"))
            page.add(afk!=null && afk.active(p)?"结束挂机":"进入挂机",FEATHER,()->run(p,"Essentials","essentials:afk"));
        show(p,page.close());
    }

    void show(Player p,Page page) { menus.show(p,page); }
    void back(Player p) { home(p); }

    private boolean spaceAllowed(Player p) {
        return enabled("ShengGalaDimensions") && !p.hasPermission("shenggala.dimensions.deny.play");
    }

    private void mods(Player p) {
        Page page=new Page("模组玩法","圣旮旯群组服 · 选择玩法或查看说明");
        if (enabled("GALThirst")) page.add("饮水生存",GLASS_BOTTLE,()->water(p));
        if (spaceAllowed(p)) page.add("星系探索",NETHER_STAR,()->space(p));
        if (enabled("NeteasePets")) page.add("狐狸伙伴",BONE,()->run(p,"NeteasePets","neteasepets:npets menu"));
        if (enabled("LuoGameBalance")) page.add("生存再平衡",ANVIL,()->balance(p));
        if (enabled("Minigames") && p.hasPermission("minigames.play"))
            page.add("每日小游戏",TNT,()->run(p,"Minigames","minigames:mg menu"));
        if (!enabled("GALThirst") && p.hasPermission("galhub.switch"))
            page.add("前往生存服",COMPASS,()->connect(p,"survival"));
        if (enabled("SpigotMaster") && p.hasPermission("mastergal.pack"))
            page.add("重新请求资源包",CHEST,()->action(p,"SpigotMaster","spigotmaster:galpack",()->mods(p)));
        show(p,page.back(()->home(p)));
    }
    private void balance(Player p) {
        Page page=new Page("生存再平衡","右键工作站加工装备，个人幻翼设置仅影响自己")
                .add("铁砧 · 修理、合并与改名",ANVIL,()->balanceInfo(p,"铁砧加工","铁砧按等级结算，同时显示经验点。砂轮会移除全部附魔，清除诅咒需额外支付经验点。"))
                .add("附魔工坊 · 提取与拆分",ENCHANTED_BOOK,()->balanceInfo(p,"附魔工坊","右键铁砧选择提取或拆分，再从背包选择装备或附魔书。确认前会显示所需普通书、经验点和等级变化。"))
                .add("锻造台 · 升级与纹饰",IRON_PICKAXE,()->balanceInfo(p,"锻造台","模板可重复使用。铁升钻石按原配方的钻石数量收费，保留名字、附魔和耐久比例。可免费清除纹饰，不返还材料。"));
        Plugin balance=Bukkit.getPluginManager().getPlugin("LuoGameBalance");
        if (balance!=null && balance.isEnabled()) {
            try {
                boolean active=(boolean)balance.getClass().getMethod("phantomsEnabled",Player.class).invoke(balance,p);
                page.add("个人幻翼 · "+(active?"已开启":"已关闭"),FEATHER,()->phantoms(p,balance));
            } catch (NoSuchMethodException olderVersion) {
                show(p,page.back(()->mods(p))); return;
            } catch (ReflectiveOperationException error) {
                getLogger().warning(error.toString());
            }
        }
        show(p,page.back(()->mods(p)));
    }
    private void phantoms(Player p,Plugin balance) {
        if (!balance.isEnabled()) { mods(p); return; }
        try {
            PhantomSettings.State state=PhantomSettings.read(balance,p);
            show(p,new Page("个人幻翼 · "+(state.active?"已开启":"已关闭"),state.hint())
                    .add(state.active?"关闭我的幻翼":"开启我的幻翼",FEATHER,()->{
                        if (!balance.isEnabled()) { mods(p); return; }
                        try {
                            PhantomSettings.toggle(balance,p);
                            phantoms(p,balance);
                        } catch (ReflectiveOperationException error) {
                            getLogger().warning(error.toString());
                            p.sendMessage("幻翼设置未能保存，请稍后重试。");
                            phantoms(p,balance);
                        }
                    })
                    .add("幻翼膜 · 查看配方",PAPER,()->phantomRecipe(p,balance))
                    .back(()->balance(p)));
        } catch (ReflectiveOperationException error) {
            getLogger().warning(error.toString());
            p.sendMessage("幻翼状态暂不可用，请稍后重试。");
            balance(p);
        }
    }
    private void phantomRecipe(Player p,Plugin balance) {
        if (!balance.isEnabled()) { mods(p); return; }
        try {
            PhantomSettings.State state=PhantomSettings.read(balance,p);
            show(p,new Page("幻翼膜 · 无序合成",(state.active?"当前幻翼已开启，关闭后才能合成。":"当前幻翼已关闭，可合成。")
                    +"皮革 ×1、羽毛 ×2、线 ×1，各放一格，任意排列可合成 1 张幻翼膜。开启幻翼时禁用此替代配方。")
                    .back(()->phantoms(p,balance)));
        } catch (ReflectiveOperationException error) {
            getLogger().warning(error.toString());
            p.sendMessage("幻翼状态暂不可用，请稍后重试。");
            balance(p);
        }
    }
    private void balanceInfo(Player p,String title,String content) {
        show(p,new Page(title,content).back(()->balance(p)));
    }

    private void water(Player p) {
        Plugin thirst=Bukkit.getPluginManager().getPlugin("GALThirst");
        if (thirst==null || !thirst.isEnabled()) { mods(p); return; }
        String hint="查看口渴值、制作方法和净水流程";
        try { hint=(String)thirst.getClass().getMethod("hydrationStatus",Player.class).invoke(thirst,p); }
        catch (ReflectiveOperationException ignored) {}
        Page page=new Page("饮水生存",hint);
        final String status=hint;
        page.add("饮水状态",GLASS_BOTTLE,()->show(p,new Page("饮水状态",status)
            .add(status,GLASS_BOTTLE,()->water(p)).back(()->water(p))));
        page.add("开启或关闭饮水玩法",LEVER,()->action(p,"GALThirst","galthirst:thirst toggle",()->water(p)));
        page.add("取水与容器",GLASS_BOTTLE,()->guide(p,false));
        page.add("过滤与净化",PAPER,()->guide(p,true));
        page.add("解锁配方",BOOK,()->action(p,"GALThirst","galthirst:thirst recipes",()->water(p)));
        if (p.hasPermission("galthirst.refill")) page.add("补满水分",GLASS_BOTTLE,()->{
            if (p.hasPermission("galthirst.refill")) run(p,"GALThirst","galthirst:thirst refill");
            water(p);
        });
        show(p,page.back(()->mods(p)));
    }

    private void guide(Player p,boolean filters) {
        Page page=new Page(filters?"过滤与净化":"取水与容器",filters?"主手持水，副手持滤网，潜行右击过滤":"手持容器右击水源，水质受环境影响");
        if (filters) {
            page.add("普通滤网 · 8 次",PAPER,()->tip(p,"普通滤网","四根木棍围住线，一次净化，能用 8 次",true));
            page.add("木炭滤网 · 16 次",PAPER,()->tip(p,"木炭滤网","四根木棍围住木炭，一次净化，能用 16 次",true));
            page.add("修复脏滤网",PAPER,()->tip(p,"修复滤网","将脏滤网与线合成普通滤网",true));
            page.add("煮沸瓶装水",GLASS_BOTTLE,()->tip(p,"煮沸瓶装水","用熔炉或营火净化未达最高水质的水瓶",true));
        } else {
            page.add("玻璃瓶",GLASS_BOTTLE,()->tip(p,"玻璃瓶","三块玻璃摆成 V 形，可取水和酿造",false));
            page.add("木杯",GLASS_BOTTLE,()->tip(p,"木杯","三块木板摆成 L 形做 4 个，背包就能做。每杯补 8 点",false));
            page.add("水壶 · 五份",GLASS_BOTTLE,()->tip(p,"水壶","三张皮革摆成 V 形，每份补充 6 点",false));
            page.add("陶碗",GLASS_BOTTLE,()->tip(p,"陶碗","合成三个黏土球制成生陶碗，再烧制",false));
        }
        show(p,page.back(()->water(p)));
    }

    private void tip(Player p,String title,String text,boolean filters) {
        show(p,new Page(title,text).add("解锁配方",BOOK,()->action(p,"GALThirst","galthirst:thirst recipes",()->tip(p,title,text,filters)))
            .back(()->guide(p,filters)));
    }

    private void space(Player p) {
        if (!spaceAllowed(p)) { mods(p); return; }
        Page page=new Page("星系探索","进入航行终端，检查装备或解锁配方");
        page.add("航行终端",NETHER_STAR,()->spaceAction(p,"terminal"));
        page.add("穿戴装备",IRON_CHESTPLATE,()->spaceAction(p,"gear"));
        page.add("检查氧气",GLASS_BOTTLE,()->spaceAction(p,"oxygen"));
        page.add("解锁配方",BOOK,()->spaceAction(p,"guide"));
        page.add("安全返航",COMPASS,()->spaceAction(p,"return"));
        if (spaceDebugAllowed(p)) {
            page.add("调试 · 物品目录",CHEST,()->spaceDebug(p,"items"));
            page.add("调试 · 直达月球",ENDER_PEARL,()->spaceDebug(p,"enter"));
        }
        page.back(()->mods(p));
        show(p,page);
    }

    private boolean spaceDebugAllowed(Player p) {
        return spaceAllowed(p) && p.hasPermission("shenggala.dimensions.admin")
                && !p.hasPermission("shenggala.dimensions.deny.debug");
    }

    private void spaceDebug(Player p,String action) {
        if (spaceDebugAllowed(p))
            run(p,"ShengGalaDimensions","shenggaladimensions:space "+action);
    }

    private void spaceAction(Player p,String action) {
        if (!spaceAllowed(p)) return;
        Plugin dimensions=Bukkit.getPluginManager().getPlugin("ShengGalaDimensions");
        try {
            dimensions.getClass().getMethod("openGameplay",Player.class,String.class).invoke(dimensions,p,action);
        } catch (ReflectiveOperationException failure) {
            getLogger().log(java.util.logging.Level.WARNING,"Cannot open space action "+action,failure);
            p.sendMessage("星系终端暂不可用。");
        }
    }

    private void servers(Player p) {
        if (!p.hasPermission("galhub.switch")) { home(p); return; }
        Page page=new Page("切换服务器","点击目标服务器即可连接");
        page.add("大厅",COMPASS,()->connect(p,"lobby"))
            .add("生存服",IRON_PICKAXE,()->connect(p,"survival"))
            .add("起床战争",IRON_SWORD,()->connect(p,"bw"))
            .add("每日小游戏",TNT,()->connect(p,"minigames"))
            .add("第零公理 · 筹备中",NETHER_STAR,()->axiom(p))
            .back(()->home(p));
        show(p,page);
    }

    private void axiom(Player p) {
        if (!p.hasPermission("galhub.switch")) { home(p); return; }
        show(p,new Page("第零公理",
                "在星光抵达以前 · 官方多人服\n独立 1.7.10 Forge 体验\n正在筹备，开放时间另行公告。")
                .add("暂未开放",NETHER_STAR,()->{
                    p.sendMessage("§e第零公理：在星光抵达以前（官方多人服）正在筹备，暂未开放。");
                    servers(p);
                }).back(()->servers(p)));
    }

    private void connect(Player p,String id) {
        if (!connected(p) || !p.hasPermission("galhub.switch")) return;
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        try (DataOutputStream data=new DataOutputStream(buffer)) {
            data.writeUTF("Connect"); data.writeUTF(id);
        } catch (IOException impossible) { throw new IllegalStateException(impossible); }
        p.sendPluginMessage(this,"BungeeCord",buffer.toByteArray());
    }

    private boolean touch(Player p) {
        Plugin device=Bukkit.getPluginManager().getPlugin("GALDevice");
        if (device==null || !device.isEnabled() || !enabled("GALTouchCombat")) return false;
        try { return Boolean.TRUE.equals(device.getClass().getMethod("eligible",Player.class).invoke(device,p)); }
        catch (ReflectiveOperationException unsupported) { return false; }
    }

    private String combatLabel(Player p) {
        Plugin plugin=Bukkit.getPluginManager().getPlugin("GALTouchCombat");
        if (plugin!=null && plugin.isEnabled()) {
            try {
                Object java=plugin.getClass().getMethod("selectedJava",Player.class).invoke(plugin,p);
                if (java instanceof Boolean) return "战斗模式 · "+((Boolean)java?"Java":"基岩触屏");
            } catch (ReflectiveOperationException unavailable) {
                // Older builds do not expose a mode getter.
            }
        }
        return "战斗模式";
    }

    private void combatPage(Player p) {
        if (!touch(p)) {
            p.sendMessage("§e当前输入设备不支持触屏战斗切换。");
            return;
        }
        Page page=new Page(combatLabel(p),"选择近战模式，切换输入设备后将重新检查资格");
        page.add("Java 战斗",IRON_SWORD,()->combat(p,"java",()->combatPage(p)))
            .add("触屏战斗",DIAMOND_SWORD,()->combat(p,"bedrock",()->combatPage(p)));
        show(p,page.back(()->home(p)));
    }

    private void combat(Player p,String mode,Runnable render) {
        if (touch(p)) action(p,"GALTouchCombat","galtouchcombat:touchcombat "+mode,render);
        else p.sendMessage("§e当前输入设备不支持触屏战斗切换。");
    }

    private void settings(Player p) { requestChat(p,0,true); }
    private void renderSettings(Player p) {
        Page page=new Page("显示设置","聊天接收依次切换：全部、游戏内、当前子服、关闭公共聊天");
        Runnable refresh=()->settings(p);
        page.add(chatLabel(p),PAPER,()->requestChat(p,1,reopen(p)));
        Boolean sync=mcGroup.get(p.getUniqueId());
        if(sync!=null && saidMc()!=null && (sync || p.hasPermission("mcqq.said"))) {
            page.add("普通聊天同步到 MC 群 · "+(sync?"开":"关"),LEVER,()->requestChat(p,3,reopen(p)));
        }
        page.add("操作后自动返回 · "+(reopen(p)?"开":"关"),LEVER,()->{
            boolean next=!reopen(p);
            savePreference(p,next);
            p.sendMessage(next?"§a已开启操作后自动返回":"§e已关闭操作后自动返回");
            Bukkit.getScheduler().runTask(this,refresh);
        });
        if (enabled("SpigotMaster")) {
            if (p.hasPermission("mastergal.pack")) page.add("重新请求资源包",CHEST,()->action(p,"SpigotMaster","spigotmaster:galpack",refresh));
            page.add("自动选菜单",COMPASS,()->action(p,"SpigotMaster","spigotmaster:galmenu auto",refresh))
                .add("原生菜单",CHEST,()->action(p,"SpigotMaster","spigotmaster:galmenu native",refresh));
        }
        if (enabled("GALDevice")) page.add("我的设备",COMPASS,()->action(p,"GALDevice","galdevice:device",refresh));
        if (touch(p)) {
            page.add("Java 战斗",IRON_SWORD,()->combat(p,"java",refresh))
                .add("触屏战斗",DIAMOND_SWORD,()->combat(p,"bedrock",refresh));
        }
        if (enabled("GALKillFeed")) {
            page.add("击杀广播",PAPER,()->killfeed(p));
        }
        show(p,page.back(()->home(p)));
    }

    private void killfeed(Player p) {
        String status="当前状态暂不可用";
        try {
            Plugin plugin=Bukkit.getPluginManager().getPlugin("GALKillFeed");
            java.lang.reflect.Method method=plugin.getClass().getDeclaredMethod("status",Player.class);
            method.setAccessible(true);status=String.valueOf(method.invoke(plugin,p));
        } catch(ReflectiveOperationException unavailable) { /* Keep the status explicitly unknown. */ }
        Page page=new Page("击杀广播","当前："+status+"\n选择范围或显示位置，操作后刷新");
        String[] labels={"仅重要击杀","全部击杀","关闭广播","物品栏上方","聊天栏","屏幕顶部"};
        String[] args={"important","all","off","actionbar","chat","top"};
        for(int i=0;i<args.length;i++) {
            String arg=args[i];
            page.add(labels[i],PAPER,()->action(p,"GALKillFeed","galkillfeed:killfeed "+arg,()->killfeed(p)));
        }
        show(p,page.back(()->settings(p)));
    }

    private void bedwars(Player p) {
        Page page=new Page("起床战争","按模式选房，或离开当前对局");
        String[] groups={"Solo","Double","3v3v3v3","4v4v4v4","4v4"};
        String[] labels={"单人","双人","三人四队","四人四队","四人对战"};
        for (int i=0;i<groups.length;i++) {
            String group=groups[i];
            page.add(labels[i],IRON_SWORD,()->new BedWarsNavigation(this).rooms(p,group));
        }
        page.add("离开对局",BARRIER,()->confirm(p,"离开对局","确认离开当前对局？",
                ()->run(p,"BedWars1058","bw leave"),()->bedwars(p)));
        show(p,page.back(()->home(p)));
    }

    private String pending(Player p,boolean outgoing) {
        Plugin plugin=Bukkit.getPluginManager().getPlugin("LuoTP");
        try {
            Object token=plugin.getClass().getMethod("pendingToken",Player.class,boolean.class).invoke(plugin,p,outgoing);
            return token==null ? null : " "+UUID.fromString(token.toString());
        } catch (NoSuchMethodException oldPlugin) {
            return "";
        } catch (ReflectiveOperationException | IllegalArgumentException unavailable) {
            return null;
        }
    }

    private void travel(Player p) {
        boolean luo=enabled("LuoTP");
        Page page=new Page("传送与家",luo ? "LuoTP · 选择玩家发出请求，等待对方同意" : "选择本服传送方式");
        if (luo || p.hasPermission("essentials.tpa")) {
            page.add("前往玩家",ENDER_PEARL,()->request(p,luo,false));
        }
        if (luo || p.hasPermission("essentials.tpahere")) {
            page.add("邀请玩家",COMPASS,()->request(p,luo,true));
        }
        if (luo) {
            String incoming=pending(p,false), outgoing=pending(p,true);
            if (incoming!=null) {
                page.add("同意请求",EMERALD,()->action(p,"LuoTP","luotp:tpab agree"+incoming,()->travel(p)))
                    .add("拒绝请求",BARRIER,()->action(p,"LuoTP","luotp:tpab deny"+incoming,()->travel(p)));
                if (!incoming.isEmpty()) page.add("拒绝并分享坐标",COMPASS,()->
                    confirm(p,"分享你的位置","拒绝此请求，并将你当前的世界和坐标发给请求者？",
                        ()->run(p,"LuoTP","luotp:tpab location"+incoming),()->travel(p)));
            }
            if (outgoing!=null) page.add("撤回请求",ARROW,()->action(p,"LuoTP","luotp:tpab cancel"+outgoing,()->travel(p)));
        } else {
            essentials(page,p,"同意请求","tpaccept",EMERALD);
            essentials(page,p,"拒绝请求","tpdeny",BARRIER);
            essentials(page,p,"撤回请求","tpacancel",ARROW);
        }
        if (enabled("Essentials")) {
            essentials(page,p,"回家","home",CHEST);
            essentials(page,p,"返回上次位置","back",COMPASS);
            if (p.hasPermission("essentials.warp.list")) essentials(page,p,"查看地标","warp",MAP);
            if (p.hasPermission("essentials.sethome"))
                page.add("设置家",NETHER_STAR,()->confirm(p,"设置家","将当前位置设为默认家，可能覆盖原位置。",
                    ()->run(p,"Essentials","essentials:sethome"),()->travel(p)));
        }
        show(p,page.back(()->home(p)));
    }

    private void essentials(Page page,Player p,String title,String cmd,Material icon) {
        if (p.hasPermission("essentials."+cmd))
            page.add(title,icon,()->action(p,"Essentials","essentials:"+cmd,()->travel(p)));
    }

    void confirm(Player p,String title,String details,Runnable yes,Runnable no) {
        show(p,new Page(title,details).add("确认",EMERALD,()->{
            yes.run();
            resume(p,no);
        }).add("取消",BARRIER,no).back(no));
    }

    private void request(Player p,boolean luo,boolean here) {
        String command=luo ? (here?"luotp:tpb":"luotp:tpa") : (here?"essentials:tpahere":"essentials:tpa");
        String title=here?"邀请玩家":"前往玩家";
        players(p,title,"",0,target -> {
            UUID id=target.getUniqueId();
            String name=target.getName();
            confirm(p,title,here?"邀请 "+name+" 到你身边？":"请求前往 "+name+" 身边？",()->{
                Player current=Bukkit.getPlayer(id);
                if (!targetable(p,current,"") || !name.equals(current.getName())) {
                    p.sendMessage("§e玩家已离线或当前不可见。");
                    return;
                }
                run(p,luo?"LuoTP":"Essentials",command+" "+name);
            },()->request(p,luo,here));
        },()->travel(p));
    }

    private boolean targetable(Player p,Player t,String filter) {
        return t!=null && t.isOnline() && Rules.visible(t.getName(),t.getUniqueId().equals(p.getUniqueId()),p.canSee(t),filter);
    }

    void players(Player p,String title,String filter,int requested,Consumer<Player> action,Runnable back) {
        List<Player> online=new ArrayList<>();
        for (Player t:Bukkit.getOnlinePlayers()) if (targetable(p,t,filter)) online.add(t);
        online.sort(Comparator.comparing(Player::getName,String.CASE_INSENSITIVE_ORDER));
        int last=Rules.lastPage(online.size()), page=Math.min(requested,last);
        Page menu=new Page(title+" · "+(page+1)+"/"+(last+1),online.isEmpty() ? "暂无可选玩家" : "本服可选玩家 · "+online.size()+" 人");
        for (int i=page*Rules.PAGE_SIZE;i<Math.min(online.size(),(page+1)*Rules.PAGE_SIZE);i++) {
            Player target=online.get(i);
            UUID id=target.getUniqueId();
            menu.add(target.getName(),PAPER,()->{
                Player now=Bukkit.getPlayer(id);
                if (targetable(p,now,filter)) action.accept(now);
                else {
                    p.sendMessage("§e该玩家已离线或当前不可见。");
                    players(p,title,filter,page,action,back);
                }
            });
        }
        if (page>0) menu.add("上一页",ARROW,()->players(p,title,filter,page-1,action,back));
        if (page<last) menu.add("下一页",ARROW,()->players(p,title,filter,page+1,action,back));
        if (enabled("GALInput")) menu.add("搜索玩家",COMPASS,()->prompt(p,"搜索玩家","输入名字的一部分",
            name->players(p,title,name,0,action,back),()->players(p,title,filter,page,action,back)));
        menu.add(filter.isEmpty()?"刷新":"清除搜索",NETHER_STAR,()->players(p,title,"",page,action,back));
        show(p,menu.back(back));
    }
}
