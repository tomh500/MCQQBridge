package top.luotiany1.status;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.*;

public final class Status extends JavaPlugin implements Listener {
 private final Map<UUID,Scoreboard> boards=new HashMap<>(),previous=new HashMap<>();
 private Location village;
 private int networkCount=-1;
 private long countAt, lastSample;
 private String tps="…";
 private void sample() {
  long now=System.nanoTime();
  if(lastSample!=0) tps=String.format(Locale.ROOT,"%.1f",Math.min(20,100_000_000_000.0/(now-lastSample)));
  lastSample=now;
  if(Bukkit.getOnlinePlayers().isEmpty()){networkCount=-1;return;}
  try {
   java.io.ByteArrayOutputStream buf=new java.io.ByteArrayOutputStream();
   java.io.DataOutputStream out=new java.io.DataOutputStream(buf);
   out.writeUTF("PlayerCount");out.writeUTF("ALL");
   Bukkit.getOnlinePlayers().iterator().next().sendPluginMessage(this,"BungeeCord",buf.toByteArray());
  } catch(java.io.IOException ex){getLogger().warning(ex.toString());}
 }
 private String online(){
  return networkCount>=0 && System.nanoTime()-countAt<15_000_000_000L?Integer.toString(networkCount):"…";
 }
 private StatisticsExport statistics;
 public void onEnable(){
  getServer().getMessenger().registerOutgoingPluginChannel(this,"BungeeCord");
  getServer().getMessenger().registerIncomingPluginChannel(this,"BungeeCord",(channel,player,bytes)->{
   try {
    java.io.DataInputStream in=new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes));
    if("PlayerCount".equals(in.readUTF()) && "ALL".equals(in.readUTF())){
     int count=in.readInt();
     if(count>=0 && in.available()==0){networkCount=count;countAt=System.nanoTime();}
    }
   } catch(java.io.IOException ignored){}
  });
  Bukkit.getScheduler().runTaskTimer(this,this::sample,1,100);
  statistics=new StatisticsExport(this);
  saveDefaultConfig();getServer().getPluginManager().registerEvents(this,this);
  getServer().getPluginManager().registerEvents(new GuestProtection(),this);
  getServer().getPluginManager().registerEvents(new FarmProtection(()->getConfig().getBoolean("lobby")&&getConfig().getBoolean("protect-farmland",true)),this);
  if(getConfig().getBoolean("lobby")) prepareVillage();
  Bukkit.getOnlinePlayers().forEach(this::join);
  Bukkit.getScheduler().runTaskTimer(this,()->{for(Player p:Bukkit.getOnlinePlayers())statistics.capture(p,true);},20,1200);
  Bukkit.getScheduler().runTaskTimer(this,()->{for(Player p:Bukkit.getOnlinePlayers()) update(p);},20,20);
 }
 public boolean onCommand(org.bukkit.command.CommandSender sender,org.bukkit.command.Command command,String label,String[] args){
  if(command.getName().equalsIgnoreCase("galstats")){
   if(!(sender instanceof Player)){sender.sendMessage("请在游戏中查看个人统计");return true;}
   Player p=(Player)sender;
   sender.sendMessage("§b个人统计 §f"+p.getName());
   sender.sendMessage("§7游戏时间 §f"+playTime(p)+" §7死亡 §f"+stat(p,"DEATHS"));
   sender.sendMessage("§7玩家击杀 §f"+stat(p,"PLAYER_KILLS")+" §7生物击杀 §f"+stat(p,"MOB_KILLS"));
   return true;
  }
  if(!sender.hasPermission("galstatus.admin"))return true;
  if(args.length>=1&&args.length<=3&&args[0].equalsIgnoreCase("scanvillages")){
   try{int x=args.length==3?Integer.parseInt(args[1]):0,z=args.length==3?Integer.parseInt(args[2]):0;if(Math.abs((long)x)>20000||Math.abs((long)z)>20000)throw new IllegalArgumentException();VillageSurvey.start(this,sender,x,z);}catch(IllegalArgumentException invalid){sender.sendMessage("Offsets must be integers within 20000");}return true;}
  if(args.length==1&&args[0].equalsIgnoreCase("reload")){reloadConfig();if(getConfig().getBoolean("lobby")){prepareVillage();for(Player p:Bukkit.getOnlinePlayers())join(p);}sender.sendMessage("GALStatus reloaded");return true;}
  sender.sendMessage("/galstatus scanvillages | reload");return true;
 }
 private void prepareVillage(){
  World w=Bukkit.getWorlds().get(0);int cx=getConfig().getInt("village-x"),cz=getConfig().getInt("village-z");
  outer:for(int r=0;r<=24;r++)for(int x=cx-r;x<=cx+r;x++)for(int z=cz-r;z<=cz+r;z++){
   int y=w.getHighestBlockYAt(x,z)+2;while(y>1&&!w.getBlockAt(x,y-1,z).getType().isSolid())y--;String type=w.getBlockAt(x,y-1,z).getType().name();
   if(!(type.equals("GRASS")||type.equals("GRASS_BLOCK")||type.equals("GRASS_PATH")||type.equals("DIRT_PATH")||type.equals("DIRT")))continue;
   if(w.getBlockAt(x,y,z).getType()==Material.AIR&&w.getBlockAt(x,y+1,z).getType()==Material.AIR) {village=new Location(w,x+.5,y,z+.5);break outer;}
  }
  if(village==null){getLogger().severe("No safe village spawn; keeping existing spawn");return;}
  w.setSpawnLocation(village.getBlockX(),village.getBlockY(),village.getBlockZ());
  int radius=Math.max(32,Math.min(29999984,getConfig().getInt("village-radius",96)));
  double bx=village.getX(),bz=village.getZ(),size=radius*2.0;
  if(getConfig().contains("border.min-x")&&getConfig().contains("border.min-z")&&getConfig().contains("border.max-x")&&getConfig().contains("border.max-z")){
   BorderBounds bounds=BorderBounds.blocks(getConfig().getInt("border.min-x"),getConfig().getInt("border.min-z"),getConfig().getInt("border.max-x"),getConfig().getInt("border.max-z"),getConfig().getDouble("border.padding",.5));
   if(!bounds.contains(village.getX(),village.getZ(),.3))throw new IllegalArgumentException("Spawn must be inside configured border");
   bx=bounds.x;bz=bounds.z;size=bounds.size;
  }
  w.getWorldBorder().setCenter(bx,bz);w.getWorldBorder().setSize(size);
  getLogger().info("Village border: center="+w.getWorldBorder().getCenter().getX()+","+w.getWorldBorder().getCenter().getZ()+" size="+w.getWorldBorder().getSize());
  org.bukkit.plugin.Plugin spawn=Bukkit.getPluginManager().getPlugin("EssentialsSpawn");
  if(spawn!=null)try{for(String group:new String[]{"default","newbies"})spawn.getClass().getMethod("setSpawn",Location.class,String.class).invoke(spawn,village,group);}catch(ReflectiveOperationException ex){getLogger().warning("Essentials spawn update failed: "+ex.getClass().getSimpleName());}
  getLogger().info("Village spawn: "+village.getBlockX()+","+village.getBlockY()+","+village.getBlockZ());
 }
 private void join(Player p){
  statistics.connected(p);
  statistics.capture(p,true);
  previous.putIfAbsent(p.getUniqueId(),p.getScoreboard());
  if(village!=null){p.teleport(village);giveMenu(p);}update(p);
 }
 private void giveMenu(Player p){
  for(ItemStack item:p.getInventory().getContents())if(menu(item))return;
  if(p.getInventory().firstEmpty()<0){p.sendMessage("§e输入 /cd 打开菜单");return;}
  ItemStack item=new ItemStack(Material.NETHER_STAR);ItemMeta meta=item.getItemMeta();meta.setDisplayName("§b圣旮旯菜单 §7(右键)");meta.setLore(Arrays.asList("§7右键打开菜单，也可输入 /cd","§8galstatus:menu"));item.setItemMeta(meta);p.getInventory().addItem(item);
 }
 private boolean menu(ItemStack item){return item!=null&&item.hasItemMeta()&&item.getItemMeta().hasLore()&&item.getItemMeta().getLore().contains("§8galstatus:menu");}
 @EventHandler public void joined(PlayerJoinEvent e){statistics.connected(e.getPlayer());Bukkit.getScheduler().runTask(this,()->{if(e.getPlayer().isOnline())join(e.getPlayer());});}
 @EventHandler public void quit(PlayerQuitEvent e){statistics.capture(e.getPlayer(),false);boards.remove(e.getPlayer().getUniqueId());previous.remove(e.getPlayer().getUniqueId());}
 @EventHandler public void click(PlayerInteractEvent e){if(e.getHand()!=EquipmentSlot.HAND||!e.getAction().name().startsWith("RIGHT_CLICK")||!menu(e.getItem()))return;e.setCancelled(true);e.getPlayer().performCommand("galhub:cd");}
 @EventHandler public void drop(PlayerDropItemEvent e){if(menu(e.getItemDrop().getItemStack()))e.setCancelled(true);}
 @EventHandler public void move(PlayerMoveEvent e){if(village==null||e.getTo()==null||e.getTo().getWorld()!=village.getWorld())return;WorldBorder border=village.getWorld().getWorldBorder();Location center=border.getCenter();double r=border.getSize()/2;if(Math.abs(e.getTo().getX()-center.getX())>r||Math.abs(e.getTo().getZ()-center.getZ())>r){e.setTo(village.clone());e.getPlayer().sendMessage("§7已到达大厅边界。");}}
 private int stat(Player p,String... names){for(String name:names)try{return p.getStatistic(Statistic.valueOf(name));}catch(IllegalArgumentException ignored){}return 0;}
 private String playTime(Player p){long minutes=stat(p,"PLAY_ONE_MINUTE","PLAY_ONE_TICK")/1200L;return minutes/60+"h "+minutes%60+"m";}
 private String serverName(){
  String server=getConfig().getString("server-id",village!=null?"lobby":"survival");
  if(server.equals("lobby"))return "大厅";
  if(server.equals("bw"))return "起床战争";
  if(server.equals("minigames"))return "小游戏";
  return "生存服";
 }
 private void update(Player p){
  Scoreboard owned=boards.get(p.getUniqueId());
  if(!getConfig().getBoolean("scoreboard.enabled",true)){
   if(owned!=null&&p.getScoreboard()==owned&&previous.containsKey(p.getUniqueId()))p.setScoreboard(previous.get(p.getUniqueId()));
   return;
  }
  if(getConfig().getBoolean("scoreboard.yield-to-game",true)&&p.getScoreboard()!=owned&&p.getScoreboard().getObjective(DisplaySlot.SIDEBAR)!=null)return;
  if(owned!=null&&p.getScoreboard()!=owned){previous.put(p.getUniqueId(),p.getScoreboard());p.setScoreboard(owned);}
  Scoreboard b=boards.get(p.getUniqueId());if(b==null){b=Bukkit.getScoreboardManager().getNewScoreboard();Objective o=b.registerNewObjective("galstatus","dummy");o.setDisplayName("§b圣旮旯群组服");o.setDisplaySlot(DisplaySlot.SIDEBAR);for(int i=0;i<12;i++){String key=ChatColor.values()[i].toString();Team t=b.registerNewTeam("line"+i);t.addEntry(key);o.getScore(key).setScore(12-i);}boards.put(p.getUniqueId(),b);p.setScoreboard(b);}
  String[] lines={"§f"+p.getName(),"§7所在：§f"+serverName(),"§7生命：§c"+(int)Math.ceil(p.getHealth())+" §7饥饿：§6"+p.getFoodLevel(),"§7等级：§a"+p.getLevel(),"§7玩家击杀：§f"+stat(p,"PLAYER_KILLS"),"§7生物击杀：§f"+stat(p,"MOB_KILLS"),"§7死亡次数：§f"+stat(p,"DEATHS"),"§7游戏时间：§f"+playTime(p),"§7全服在线：§f"+online(),"§7TPS：§f"+tps,"§8────────────","§e输入 /cd 打开菜单"};
  for(int i=0;i<lines.length;i++){String v=lines[i];if(v.length()>32)v=v.substring(0,32);Team t=b.getTeam("line"+i);int cut=Math.min(16,v.length());if(cut>0&&v.charAt(cut-1)=='§')cut--;String prefix=v.substring(0,cut),suffix=ChatColor.getLastColors(prefix)+v.substring(cut);if(suffix.length()>16)suffix=suffix.substring(0,16);if(!prefix.equals(t.getPrefix()))t.setPrefix(prefix);if(!suffix.equals(t.getSuffix()))t.setSuffix(suffix);}
 }
 public void onDisable(){if(statistics!=null){for(Player p:Bukkit.getOnlinePlayers())statistics.capture(p,false);statistics.close();}for(Player p:Bukkit.getOnlinePlayers())if(p.getScoreboard()==boards.get(p.getUniqueId())&&previous.containsKey(p.getUniqueId()))p.setScoreboard(previous.get(p.getUniqueId()));boards.clear();previous.clear();}
}
