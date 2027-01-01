package top.luotiany1.mcqq.crossplay;

import java.io.InputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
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
