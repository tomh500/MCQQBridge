package top.luotiany1.dimensions;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.ItemStack;

/** Spigot 26.2/26.3 handles pick-block entirely inside the packet listener, without a Bukkit event. */
final class CreativePick implements Listener {
    private static final String HANDLER = "dimensions_pick_block";
    private final DimensionPlugin plugin;
    private final Map<UUID, Channel> channels = new HashMap<>();
    private Bindings bindings;
    private boolean warned;

    CreativePick(DimensionPlugin plugin) {
        this.plugin = plugin;
    }

    void register() {
        try {
            bindings = new Bindings();
            plugin.getServer().getPluginManager().registerEvents(this, plugin);
            plugin.getServer().getOnlinePlayers().forEach(this::attach);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            warn(unsupported);
        }
    }

    private void warn(Throwable failure) {
        if (!warned) {
            warned = true;
            plugin.getLogger().log(Level.WARNING, "Custom creative pick unavailable, using vanilla behavior", failure);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void joined(PlayerJoinEvent event) { attach(event.getPlayer()); }

    @EventHandler
    public void quit(PlayerQuitEvent event) { detach(channels.remove(event.getPlayer().getUniqueId())); }

    @EventHandler
    public void disabled(PluginDisableEvent event) {
        if (event.getPlugin() != plugin) return;
        channels.values().forEach(CreativePick::detach);
        channels.clear();
    }

    private static void detach(Channel channel) {
        if (channel != null && channel.pipeline().get(HANDLER) != null) channel.pipeline().remove(HANDLER);
    }

    private void attach(Player player) {
        try {
            var handle = bindings.handle.invoke(player);
            var listener = bindings.listener.get(handle);
            var channel = (Channel) bindings.channel.get(bindings.connection.get(listener));
            if (channels.get(player.getUniqueId()) == channel) return;
            channel.pipeline().addBefore("packet_handler", HANDLER, new ChannelInboundHandlerAdapter() {
                @Override public void channelRead(ChannelHandlerContext ctx, Object message) {
                    if (bindings.pickPacket.isInstance(message)) {
                        ctx.fireChannelRead(bindings.wrap(message, listener, handle,
                                packet -> pick(player, handle, listener, packet)));
                    } else ctx.fireChannelRead(message);
                }
            });
            detach(channels.put(player.getUniqueId(), channel));
        } catch (ReflectiveOperationException | RuntimeException unsupported) {
            warn(unsupported);
        }
    }

    private boolean pick(Player player, Object handle, Object listener, Object packet) {
        if (!plugin.isEnabled() || !player.isOnline() || player.getGameMode() != GameMode.CREATIVE
                || !DimensionPlugin.canPlay(player)) return false;
        try {
            Object pos = bindings.position.invoke(packet);
            if (!(boolean) bindings.inRange.invoke(handle, pos, 1.0)) return false;
            int x = (int) bindings.x.invoke(pos);
            int y = (int) bindings.y.invoke(pos);
            int z = (int) bindings.z.invoke(pos);
            var world = player.getWorld();
            if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4))
                return false;
            var block = world.getBlockAt(x, y, z);
            String id = plugin.pickBlockId(block);
            if (id == null) return false;
            Object stack = bindings.toNative.invoke(null, plugin.earthItem(id, 1));
            bindings.tryPick.invoke(listener, stack);
            return true;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            warn(failure);
            return false;
        }
    }

    static final class Bindings {
        final Class<?> pickPacket = type("net.minecraft.network.protocol.game.ServerboundPickItemFromBlockPacket");
        final Class<?> packet = type("net.minecraft.network.protocol.Packet");
        final Class<?> player = type("net.minecraft.server.level.ServerPlayer");
        final Class<?> pos = type("net.minecraft.core.BlockPos");
        final Method handle = type("org.bukkit.craftbukkit.entity.CraftPlayer").getMethod("getHandle");
        final Field listener = player.getField("connection");
        final Field connection = type("net.minecraft.server.network.ServerCommonPacketListenerImpl").getDeclaredField("connection");
        final Field channel = connection.getType().getField("channel");
        final Method position = pickPacket.getMethod("pos");
        final Method x = pos.getMethod("getX"), y = pos.getMethod("getY"), z = pos.getMethod("getZ");
        final Method inRange = player.getMethod("isWithinBlockInteractionRange", pos, double.class);
        final Method level = player.getMethod("level");
        final Method ensure = type("net.minecraft.network.protocol.PacketUtils").getMethod("ensureRunningOnSameThread",
                packet, type("net.minecraft.network.PacketListener"), type("net.minecraft.server.level.ServerLevel"));
        final Method toNative = type("org.bukkit.craftbukkit.inventory.CraftItemStack").getMethod("asNMSCopy", ItemStack.class);
        final Method tryPick = listener.getType().getDeclaredMethod("tryPickItem", toNative.getReturnType());

        Bindings() throws ReflectiveOperationException {
            connection.setAccessible(true);
            tryPick.setAccessible(true);
        }

        private static Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName(name, false, CreativePick.class.getClassLoader());
        }

        // Keep connection checks and packet ordering. Vanilla queues this wrapper on the server thread.
        Object wrap(Object original, Object expected, Object handle, java.util.function.Predicate<Object> consume) {
            return Proxy.newProxyInstance(packet.getClassLoader(), new Class<?>[]{packet}, (self, method, args) -> {
                try {
                    if (method.getName().equals("handle") && args[0] == expected) {
                        ensure.invoke(null, self, expected, level.invoke(handle));
                        if (consume.test(original)) return null;
                    }
                    return method.invoke(original, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
        }
    }
}
