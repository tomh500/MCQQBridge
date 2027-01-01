package top.luotiany1.mcqq.crossplay;

import java.lang.reflect.Proxy;
import java.util.*;
import org.bukkit.Material;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

public final class GalItemsTest {
    public static void main(String[] args) {
        Plugin owner = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class}, (proxy, method, values) -> {
                    if ("getName".equals(method.getName())) return "Demo";
                    throw new UnsupportedOperationException(method.getName());
                });
        GalItems items = new GalItems();
        Map<String, ItemStack> batch = new LinkedHashMap<>();
        ItemStack paper = new ItemStack(Material.PAPER);
        ItemStack stick = new ItemStack(Material.STICK);
        batch.put("demo:a", paper);
        items.register(owner, batch, stack -> stack.getType() == Material.PAPER ? "demo:a" : "demo:b");
        batch.clear();
        items.register(owner, Collections.singletonMap("demo:b", stick),
                stack -> stack.getType() == Material.STICK ? "demo:b" : null);
        items.register(owner, Collections.emptyMap());
        assert "demo:a".equals(items.modelKey(paper));
        assert "demo:b".equals(items.modelKey(stick));
        assert items.modelKey(new ItemStack(Material.STONE)) == null;
        paper.setAmount(3);
        items.create("demo:a").setAmount(5);
        assert items.create("demo:a").getAmount() == 1;
        batch.put("demo:c", stick);
        batch.put("demo:d", paper);
        try {
            items.register(owner, batch);
            throw new AssertionError("Invalid batch accepted");
        } catch (IllegalArgumentException expected) {
            items.register(owner, Collections.singletonMap("demo:c", stick));
        }
        items.onDisable(new PluginDisableEvent(owner));
        assert items.modelKey(paper) == null;
        assert items.modelKey(stick) == null;
        items.register(owner, Collections.singletonMap("demo:a", stick));
    }
}
