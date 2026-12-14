package top.luotiany1.device;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.command.*;
public final class DevicePlugin extends JavaPlugin implements PluginMessageListener,Listener {
 private byte[] key;
 private final Map<UUID,Pending> pending=new HashMap<>();
 private final Map<UUID,Snapshot> devices=new HashMap<>();
 private static final class Pending {final Player player;final String nonce=UUID.randomUUID().toString();final long started=System.nanoTime();Pending(Player p){player=p;}}
 public static final class Snapshot {
  public final boolean bedrock; public final String platform,inputMode,deviceModel;
  private final long received=System.nanoTime();
  Snapshot(boolean b,String p,String i,String m){bedrock=b;platform=p;inputMode=i;deviceModel=m;}
  public boolean eligible(){return Wire.eligible(platform,inputMode,bedrock);}
 }
 @Override public void onEnable(){
  saveDefaultConfig();key=Wire.secret(getConfig().getString("shared-secret",""));
  if(key==null){getLogger().warning("Configure the proxy shared-secret before device detection is available");return;}
  getServer().getMessenger().registerIncomingPluginChannel(this,Wire.CHANNEL,this);
  getServer().getMessenger().registerOutgoingPluginChannel(this,Wire.CHANNEL);
  getServer().getPluginManager().registerEvents(this,this);
  getServer().getScheduler().runTaskTimer(this,()->{for(Player p:Bukkit.getOnlinePlayers())query(p);},20,40);
 }
 private void query(Player p){
  Pending request=new Pending(p);pending.put(p.getUniqueId(),request);
  try{p.sendPluginMessage(this,Wire.CHANNEL,Wire.pack(key,"query",p.getUniqueId().toString(),request.nonce));}catch(Exception e){devices.remove(p.getUniqueId());}
 }
 @Override public void onPluginMessageReceived(String channel,Player p,byte[] data){
  if(!Wire.CHANNEL.equals(channel)||key==null)return;
  Pending request=pending.get(p.getUniqueId());
  if(request==null||request.player!=p||System.nanoTime()-request.started>3000000000L)return;
  try{
   String[] fields=Wire.read(key,data);
   if(fields==null||fields.length!=7||!"snapshot".equals(fields[0])||!p.getUniqueId().toString().equals(fields[1])||!request.nonce.equals(fields[2]))return;
   pending.remove(p.getUniqueId());
   devices.put(p.getUniqueId(),new Snapshot("true".equals(fields[3]),fields[4],fields[5],Wire.clean(fields[6])));
  }catch(Exception ignored){}
 }
 /** Returns null when the current player connection has no fresh proxy response. Server thread only. */
 public Snapshot snapshot(Player p){
  if(!Bukkit.isPrimaryThread())throw new IllegalStateException("Server thread required");
  Snapshot s=devices.get(p.getUniqueId());
  return p.isOnline()&&Bukkit.getPlayer(p.getUniqueId())==p&&s!=null&&System.nanoTime()-s.received<5000000000L?s:null;
 }
 /** Trusted proxy reports Bedrock, a supported non-Windows platform, and current touch input. */
 public boolean eligible(Player p){Snapshot s=snapshot(p);return s!=null&&s.eligible();}
 @EventHandler public void quit(PlayerQuitEvent e){pending.remove(e.getPlayer().getUniqueId());devices.remove(e.getPlayer().getUniqueId());}
 @Override public void onDisable(){pending.clear();devices.clear();}
 static String platformName(String os) {
  switch(os) {
   case "GOOGLE": return "Android";
   case "AMAZON": return "Amazon Fire OS";
   case "IOS": return "iOS / iPadOS";
   case "UWP": case "WIN32": return "Windows";
   case "WINDOWS_PHONE": return "Windows Phone";
   case "NX": return "Nintendo Switch";
   case "PS4": return "PlayStation";
   case "XBOX": return "Xbox";
   case "OSX": return "macOS";
   default: return os;
  }
 }
 static String inputName(String mode) {
  switch(mode) {
   case "KEYBOARD_MOUSE": return "键盘鼠标";
   case "TOUCH": return "触屏";
   case "CONTROLLER": return "手柄";
   default: return mode;
  }
 }
 @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
  Player target=args.length==0&&sender instanceof Player?(Player)sender:args.length==1?Bukkit.getPlayerExact(args[0]):null;
  if(target==null){sender.sendMessage("/device [在线玩家]");return true;}
  if(sender!=target&&!sender.hasPermission("galdevice.inspect")){sender.sendMessage("没有查看其他玩家设备的权限");return true;}
  Snapshot s=snapshot(target);
  sender.sendMessage(s==null?"设备信息暂不可用":!s.bedrock?"Java 客户端":"基岩平台 "+platformName(s.platform)+"，当前输入 "+inputName(s.inputMode)+"，设备型号 "+(s.deviceModel.isEmpty()?"未提供":s.deviceModel)+"，触屏战斗资格 "+(s.eligible()?"符合":"不符合"));return true;
 }
}
