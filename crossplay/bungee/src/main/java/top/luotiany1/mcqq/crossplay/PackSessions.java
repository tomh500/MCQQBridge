package top.luotiany1.mcqq.crossplay;

import java.io.InputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.dialog.ConfirmationDialog;
import net.md_5.bungee.api.dialog.DialogBase;
import net.md_5.bungee.api.dialog.action.ActionButton;
import net.md_5.bungee.api.dialog.action.RunCommandAction;
import net.md_5.bungee.api.dialog.body.PlainMessageBody;
import net.md_5.bungee.protocol.ProtocolConstants;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.PluginMessageEvent;
import org.geysermc.floodgate.api.FloodgateApi;

/** The proxy owns one decision per Java connection, across backend switches. */
final class PackSessions {
    static final String CHANNEL="mcqq:galpack";
    private final Map<ProxiedPlayer,Request> sessions=new ConcurrentHashMap<>();
    private final Properties index=new Properties();
    private final int modern;
    private static final class Request {
        final Server source;
        final String id=UUID.randomUUID().toString();
        final long sent=System.nanoTime();
        String result="SENT";
        Request(Server source){ this.source=source; }
    }
    PackSessions(Path file) throws java.io.IOException {
        try(InputStream in=Files.newInputStream(file)){index.load(in);}
        modern=Integer.parseInt(index.getProperty("modernProtocol"));
        for(String name:new String[]{"base","full"})
            if(!index.getProperty(name,"").matches("[a-f0-9]{40}")) throw new java.io.IOException("Invalid pack hash");
        for(String key:new String[]{"origin","origin.radmin","origin.ipv4","origin.ipv6"})
            if((key.equals("origin") || index.containsKey(key)) &&
               !index.getProperty(key,"").matches("https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?"))
                throw new java.io.IOException("Invalid pack origin: "+key);
    }
    static String origin(Properties index, SocketAddress peer) {
        String fallback=index.getProperty("origin");
        if(!(peer instanceof InetSocketAddress)) return fallback;
        InetAddress address=((InetSocketAddress)peer).getAddress();
        if(address instanceof Inet6Address) return index.getProperty("origin.ipv6",fallback);
        if(!(address instanceof Inet4Address)) return fallback;
        String ipv4=index.getProperty("origin.ipv4",fallback);
        return address.getAddress()[0]==26 ? index.getProperty("origin.radmin",ipv4) : ipv4;
    }
    void remove(ProxiedPlayer p){sessions.remove(p);}
    private static TextComponent choice(String label,String command){
        TextComponent button=new TextComponent(label);
        button.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,command));
        return button;
    }
    void local(ProxiedPlayer p){
        sessions.computeIfPresent(p,(player,req)->{
            if("ASK".equals(req.result)){
                req.result="LOCAL";
                p.sendMessage(new TextComponent("请在游戏选项里自行启用资源包。需要服务器下载时输入 /galpack。"));
            }
            return req;
        });
    }
    void handle(PluginMessageEvent e) {
        if(!(e.getSender() instanceof Server) || !(e.getReceiver() instanceof ProxiedPlayer) || e.getData().length>100)return;
        ProxiedPlayer p=(ProxiedPlayer)e.getReceiver();
        Server server=(Server)e.getSender();
        if(p.getServer()!=server || !p.isConnected())return;
        String msg=new String(e.getData(), StandardCharsets.US_ASCII);
        boolean retry="RETRY".equals(msg);
        if(FloodgateApi.getInstance().isFloodgatePlayer(p.getUniqueId())){
            if(retry)server.sendData(CHANNEL,new byte[]{0});
            return;
        }
        sessions.compute(p,(player,old)->{
            if(!p.isConnected() || p.getServer()!=server)return old;
            if(!retry && !"JOIN".equals(msg)){
                if(old!=null && old.source==server && msg.startsWith(old.id+" ") &&
                   ("SENT".equals(old.result)||"ACCEPTED".equals(old.result))){
                    String result=msg.substring(old.id.length()+1);
                    if(result.matches("SUCCESSFULLY_LOADED|ACCEPTED|DECLINED|FAILED_DOWNLOAD|FAILED_RELOAD|DISCARDED|INVALID_URL"))
                        old.result=result;
                }
                return old;
            }
            if(!retry){
                if(old!=null)return old;
                Request prompt=new Request(null);
                prompt.result="ASK";
                if(p.getPendingConnection().getVersion()>=ProtocolConstants.MINECRAFT_1_21_6){
                    DialogBase base=new DialogBase(new TextComponent("选择资源包加载方式"),null,
                        Collections.emptyList(),Collections.singletonList(new PlainMessageBody(
                            new TextComponent("已安装资源包？选择「自己加载」即可跳过下载。"),300)),
                        true,false,DialogBase.AfterAction.CLOSE);
                    p.showDialog(new ConfirmationDialog(base,
                        new ActionButton(new TextComponent("从服务器下载"),new RunCommandAction("/galpack")),
                        new ActionButton(new TextComponent("自己加载"),new RunCommandAction("/galpacklocal"))));
                    return prompt;
                }
                TextComponent line=new TextComponent("资源包怎么加载？ ");
                line.addExtra(choice("§a[从服务器下载]","/galpack"));
                line.addExtra(choice("  §b[自己加载]","/galpacklocal"));
                line.addExtra("  不选则不下载。");
                p.sendMessage(line);
                return prompt;
            }
            if(old!=null && old.source!=null) {
                long age=TimeUnit.NANOSECONDS.toSeconds(System.nanoTime()-old.sent);
                if(age<10) {
                    server.sendData(CHANNEL,new byte[]{1});
                    return old;
                }
            }
            Request req=new Request(server);
            String hash=index.getProperty(p.getPendingConnection().getVersion()>=modern?"full":"base");
            String url=origin(index,p.getSocketAddress())+"/crossplay-"+hash+".zip";
            server.sendData(CHANNEL,(req.id+" "+url+" "+hash).getBytes(StandardCharsets.US_ASCII));
            return req;
        });
    }
}
