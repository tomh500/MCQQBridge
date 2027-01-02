package top.luotiany1.galhub;

public final class AfkBindingsProbe {
    public static void main(String[] args) throws Exception {
        // Modern registries need a running server; AfkRuntimeProbe covers that path.
        String player="org.bukkit.craftbukkit.v1_12_R1.entity.CraftPlayer";
        AfkPackets.Bindings b=new AfkPackets.Bindings(Class.forName(player,false,AfkBindingsProbe.class.getClassLoader()));
        if(!b.channel.getType().getName().equals("io.netty.channel.Channel")) throw new AssertionError("channel");
        if(!b.packet.isInterface()) throw new AssertionError("packet interface");
        if(!b.ensure.getReturnType().equals(void.class)) throw new AssertionError("native thread queue");
        System.out.println("PASS AFK native bindings: "+player);
    }
}
