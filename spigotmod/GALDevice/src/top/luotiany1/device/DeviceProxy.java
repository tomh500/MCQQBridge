package top.luotiany1.device;
import java.io.*;
import net.md_5.bungee.api.plugin.*;
import net.md_5.bungee.api.connection.*;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.event.EventHandler;
import net.md_5.bungee.config.*;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.floodgate.api.player.FloodgatePlayer;
import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.connection.GeyserConnection;
public final class DeviceProxy extends Plugin implements Listener {
 private byte[] key;
 @Override public void onEnable() {
  try {
   getDataFolder().mkdirs();File file=new File(getDataFolder(),"config.yml");
   if(!file.exists())try(InputStream in=getResourceAsStream("config.yml")){java.nio.file.Files.copy(in,file.toPath());}
   key=Wire.secret(ConfigurationProvider.getProvider(YamlConfiguration.class).load(file).getString("shared-secret",""));
   if(key==null){getLogger().warning("Configure shared-secret with the same random 32-byte Base64 key on proxy and backends");return;}
   getProxy().registerChannel(Wire.CHANNEL);getProxy().getPluginManager().registerListener(this,this);
  }catch(Exception e){throw new IllegalStateException("Device configuration failed",e);}
 }
 @EventHandler public void message(PluginMessageEvent event) {
  if(!Wire.CHANNEL.equals(event.getTag()))return;
  boolean cancelled=event.isCancelled();event.setCancelled(true);
  if(cancelled || !(event.getSender() instanceof Server) || !(event.getReceiver() instanceof ProxiedPlayer))return;
  ProxiedPlayer player=(ProxiedPlayer)event.getReceiver();Server server=(Server)event.getSender();
  if(player.getServer()!=server)return;
  try {
   String[] request=Wire.read(key,event.getData());
   if(request==null || request.length!=3 || !"query".equals(request[0]) || !player.getUniqueId().toString().equals(request[1]))return;
   String platform="UNKNOWN",input="UNKNOWN",model="";boolean bedrock=false;
   FloodgatePlayer flood=FloodgateApi.getInstance().getPlayer(player.getUniqueId());
   GeyserConnection connection=GeyserApi.api().connectionByUuid(player.getUniqueId());
   if(flood!=null && connection!=null){
    bedrock=true;platform=flood.getDeviceOs().name();input=connection.inputMode().name();
    // Model is only diagnostic. Eligibility uses the current Geyser input cache.
    try {Object data=connection.getClass().getMethod("getClientData").invoke(connection);model=Wire.clean((String)data.getClass().getMethod("getDeviceModel").invoke(data));}catch(ReflectiveOperationException ignored){}
   }
   server.sendData(Wire.CHANNEL,Wire.pack(key,"snapshot",request[1],request[2],Boolean.toString(bedrock),platform,input,model));
  }catch(Exception ignored) { /* Invalid packets and missing device APIs fail closed. */ }
 }
 @Override public void onDisable(){getProxy().unregisterChannel(Wire.CHANNEL);}
}
