package top.luotiany1.galhub;

import io.netty.channel.*;
import java.lang.reflect.*;
import org.bukkit.Location;
import org.bukkit.entity.Player;

final class AfkPackets extends ChannelInboundHandlerAdapter {
    private static final String NAME="galhub_afk";
    private final Hub hub;
    private final Channel channel;
    private final Bindings bindings;
    private final Object handle, listener;
    private final Runnable wake;
    private volatile Idle gate;
    private volatile boolean closed;

    AfkPackets(Hub hub,Player player,Runnable wake) throws ReflectiveOperationException {
        this.hub=hub;this.wake=wake;
        bindings=new Bindings(player.getClass());
        handle=bindings.handle.invoke(player);
        listener=bindings.listener.get(handle);
        channel=(Channel)bindings.channel.get(bindings.connection.get(listener));
        channel.pipeline().addBefore("packet_handler",NAME,this);
    }

    void enable(Location location) {if(gate==null) gate=new Idle(location);}
    void reanchor(Location location) {if(gate!=null && location!=null) gate=new Idle(location);}
    void disable() {gate=null;}
    void close() {
        closed=true;gate=null;
        if(channel.pipeline().context(this)!=null) channel.pipeline().remove(this);
    }

    static boolean moved(double ax,double ay,double az,double x,double y,double z) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && (Math.abs(x-ax)>1.0E-7 || Math.abs(y-ay)>1.0E-7 || Math.abs(z-az)>1.0E-7);
    }

    static final class Idle {
        final Location anchor;
        volatile boolean waking;
        Idle(Location location) {anchor=location.clone();}
        boolean drop(double x,double y,double z) {
            return !waking && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                    && !moved(anchor.getX(),anchor.getY(),anchor.getZ(),x,y,z);
        }
        void beginWake() {waking=true;}
    }

    @Override public void channelRead(ChannelHandlerContext ctx,Object message) throws Exception {
        Idle current=gate;
        if(closed || current==null || current.waking) {ctx.fireChannelRead(message);return;}
        Location at=current.anchor;
        boolean moving=false;
        if(bindings.flying.isInstance(message)) {
            double x=(double)bindings.x.invoke(message,at.getX());
            double y=(double)bindings.y.invoke(message,at.getY());
            double z=(double)bindings.z.invoke(message,at.getZ());
            // Invalid coordinates must still reach the native packet validator.
            if(!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                ctx.fireChannelRead(message);return;
            }
            moving=moved(at.getX(),at.getY(),at.getZ(),x,y,z);
            if(current.drop(x,y,z)) return;
        } else if(bindings.input!=null && bindings.input.isInstance(message)) {
            Object keys=bindings.keys.invoke(message);
            for(Method key:bindings.movementKeys) if((boolean)key.invoke(keys)) {moving=true;break;}
        }
        if(moving) {
            // Netty can receive a return-to-anchor packet before the queued wake runs.
            current.beginWake();
            ctx.fireChannelRead(bindings.wrap(message,listener,handle,()->{
                if(!closed && gate==current && hub.isEnabled()) wake.run();
            }));
        }
        else ctx.fireChannelRead(message);
    }

    static final class Bindings {
        final Class<?> flying,packet,input;
        final Method handle,x,y,z,ensure,level,keys;
        final Method[] movementKeys;
        final Field listener,connection,channel;
        final String dispatch;

        Bindings(Class<?> craftPlayer) throws ReflectiveOperationException {
            handle=craftPlayer.getMethod("getHandle");
            Class<?> player=handle.getReturnType();
            boolean modern=player.getName().startsWith("net.minecraft.server.level.");
            if(modern) {
                flying=Class.forName("net.minecraft.network.protocol.game.ServerboundMovePlayerPacket");
                packet=Class.forName("net.minecraft.network.protocol.Packet");
                listener=player.getField("connection");
                connection=Class.forName("net.minecraft.server.network.ServerCommonPacketListenerImpl").getDeclaredField("connection");
                channel=connection.getType().getField("channel");
                x=flying.getMethod("getX",double.class);y=flying.getMethod("getY",double.class);z=flying.getMethod("getZ",double.class);
                level=player.getMethod("level");
                ensure=Class.forName("net.minecraft.network.protocol.PacketUtils").getMethod("ensureRunningOnSameThread",
                        packet,Class.forName("net.minecraft.network.PacketListener"),Class.forName("net.minecraft.server.level.ServerLevel"));
                input=Class.forName("net.minecraft.network.protocol.game.ServerboundPlayerInputPacket");
                keys=input.getMethod("input");
                movementKeys=new Method[5];
                String[] names={"forward","backward","left","right","jump"};
                for(int i=0;i<names.length;i++) movementKeys[i]=keys.getReturnType().getMethod(names[i]);
                dispatch="handle";
            } else {
                String prefix=player.getPackage().getName()+".";
                flying=Class.forName(prefix+"PacketPlayInFlying");packet=Class.forName(prefix+"Packet");
                listener=player.getField("playerConnection");connection=listener.getType().getField("networkManager");
                channel=connection.getType().getField("channel");
                x=flying.getMethod("a",double.class);y=flying.getMethod("b",double.class);z=flying.getMethod("c",double.class);
                level=player.getMethod("x");
                ensure=Class.forName(prefix+"PlayerConnectionUtils").getMethod("ensureMainThread",packet,
                        Class.forName(prefix+"PacketListener"),Class.forName(prefix+"IAsyncTaskHandler"));
                input=null;keys=null;movementKeys=new Method[0];dispatch="a";
            }
            connection.setAccessible(true);
        }

        Object wrap(Object original,Object expected,Object handle,Runnable wake) {
            return Proxy.newProxyInstance(packet.getClassLoader(),new Class<?>[]{packet},(self,method,args)->{
                try {
                    if(method.getName().equals(dispatch) && args!=null && args.length==1 && args[0]==expected) {
                        // Use the native queue so cancellation and the first move keep packet order.
                        ensure.invoke(null,self,expected,level.invoke(handle));
                        wake.run();
                    }
                    return method.invoke(original,args);
                } catch(InvocationTargetException failure) {throw failure.getCause();}
            });
        }
    }
}
