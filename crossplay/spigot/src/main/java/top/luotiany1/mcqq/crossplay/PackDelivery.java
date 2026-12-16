package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.plugin.messaging.PluginMessageListener;

/** Only the proxy can originate a pack decision. Bungee cancels client traffic on this channel. */
final class PackDelivery implements Listener, PluginMessageListener {
    static final String CHANNEL="mcqq:galpack";
    private final SpigotMasterGAL plugin;
    private final Map<UUID,String> pending=new HashMap<>();
    PackDelivery(SpigotMasterGAL plugin){
        this.plugin=plugin;
        plugin.getServer().getPluginManager().registerEvents(this,plugin);
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin,CHANNEL,this);
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin,CHANNEL);
        plugin.getCommand("galpack").setExecutor((sender,cmd,label,args)->{
            if(sender instanceof Player)send((Player)sender,"RETRY");
            return true;
        });
    }
    void send(Player p,String msg){
        p.sendPluginMessage(plugin,CHANNEL,msg.getBytes(StandardCharsets.US_ASCII));
    }
    @EventHandler public void join(PlayerJoinEvent event){
        Player p=event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin,()->{
            if(p.isOnline() && plugin.getServer().getPlayer(p.getUniqueId())==p)send(p,"JOIN");
        },25L);
    }
    @EventHandler public void quit(PlayerQuitEvent e){ pending.remove(e.getPlayer().getUniqueId()); }
    public void onPluginMessageReceived(String channel,Player p,byte[] bytes){
        if(!CHANNEL.equals(channel)||!p.isOnline()||bytes.length>400)return;
        if(bytes.length==1){
            p.sendMessage(bytes[0]==0?"基岩版资源由代理在连接时下发，请重新连接。":"刚刚已请求过资源包，请稍后重试。");
            return;
        }
        String[] fields=new String(bytes,StandardCharsets.US_ASCII).split(" ");
        if(fields.length!=3 || !fields[0].matches("[a-f0-9-]{36}") || !fields[2].matches("[0-9a-f]{40}")
            || !fields[1].matches("https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?/crossplay-"+fields[2]+"[.]zip"))return;
        byte[] hash=new byte[20];
        for(int i=0;i<20;i++)hash[i]=(byte)Integer.parseInt(fields[2].substring(i*2,i*2+2),16);
        pending.put(p.getUniqueId(),fields[0]);
        p.setResourcePack(fields[1],hash);
    }
    @EventHandler public void status(PlayerResourcePackStatusEvent e){
        Player p=e.getPlayer();
        String id=pending.get(p.getUniqueId());
        if(id==null)return;
        String status=e.getStatus().name();
        if("DOWNLOADED".equals(status))return;
        send(p,id+" "+status);
        if(!"ACCEPTED".equals(status)){
            pending.remove(p.getUniqueId());
            if(status.startsWith("FAILED")||status.equals("INVALID_URL"))
                p.sendMessage("资源包加载失败。可用 /galpack 重新请求。");
        }
    }
}
