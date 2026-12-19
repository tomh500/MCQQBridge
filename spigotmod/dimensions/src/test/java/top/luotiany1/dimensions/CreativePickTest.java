package top.luotiany1.dimensions;

import java.lang.reflect.Proxy;
import java.util.ArrayList;

/** Offline binding and passthrough check. Run once per server JAR with its bundled libraries. */
public final class CreativePickTest {
    public static void main(String[] args) throws Exception {
        var bindings = new CreativePick.Bindings();
        var called = new ArrayList<String>();
        Object vanilla = Proxy.newProxyInstance(bindings.packet.getClassLoader(),
                new Class<?>[]{bindings.packet}, (proxy, method, values) -> {
                    called.add(method.getName());
                    return null;
                });
        Object wrapped = bindings.wrap(vanilla, new Object(), new Object(), packet -> {
            throw new AssertionError("An unrelated connection reached the inventory handler");
        });
        bindings.packet.getMethod("type").invoke(wrapped);
        bindings.packet.getMethod("handle", Class.forName("net.minecraft.network.PacketListener"))
                .invoke(wrapped, new Object[]{null});
        if (!called.equals(java.util.List.of("type", "handle"))) throw new AssertionError(called);
        if (!bindings.level.getReturnType().equals(bindings.ensure.getParameterTypes()[2]))
            throw new AssertionError("Incompatible scheduler overload");
        if (!bindings.position.getReturnType().equals(bindings.pos))
            throw new AssertionError("Incompatible packet position");
        System.out.println("PASS pick packet bindings and listener passthrough");
    }
}
