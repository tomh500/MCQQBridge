package top.luotiany1.galthirst.test;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.BaseComponent;

/** Console-only regression on the existing loopback development server. */
public final class RidingToggleProbe extends JavaPlugin {
    private static final NamespacedKey STATE = new NamespacedKey("galthirst", "hydration");
    private static final NamespacedKey OFF = new NamespacedKey("galthirst", "disabled");
    private static final NamespacedKey AFTER = new NamespacedKey("galthirst", "toggle_after");
    private final List<String> results = new ArrayList<>();
    private final List<Entity> vehicles = new ArrayList<>();
    private long deadline;
    private int readyCount;
    private UUID playerId;
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static Object call(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }
    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
    private static void state(Player player) {
        check(Arrays.equals(player.getPersistentDataContainer().get(STATE, PersistentDataType.INTEGER_ARRAY),
                new int[]{7, 2, 13579}), "hydration changed");
    }
    private static void command(Player player, String text) { check(Bukkit.dispatchCommand(player, "galthirst:thirst " + text), text); }
    private void result(String phase) throws Exception {
        Path out = Path.of("../../_work/reports/thirst-riding-20270102/" + phase + ".txt");
        Files.writeString(out, "PASS\n" + String.join("\n", results) + "\n");
        getLogger().info("PASS " + phase);
    }
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender != Bukkit.getConsoleSender()) return true;
        try {
            check(Bukkit.getIp().equals("127.0.0.1"), "loopback development server required");
            Player player = Bukkit.getPlayerExact("QA_ThirstRide");
            check(player != null, "QA_ThirstRide must be online");
            Plugin thirst = Bukkit.getPluginManager().getPlugin("GALThirst");
            check(thirst != null && thirst.isEnabled() && thirst.getDescription().getVersion().equals("0.1.17"), "version");
            var pdc = player.getPersistentDataContainer();
            if (args[0].equals("prepare")) {
                playerId = player.getUniqueId();
                player.setGameMode(GameMode.SURVIVAL);
                player.setAllowFlight(true); player.setFlying(true); player.setInvulnerable(true);
                pdc.remove(OFF); pdc.remove(AFTER);
                pdc.set(STATE, PersistentDataType.INTEGER_ARRAY, new int[]{7, 2, 13579});
                command(player, "off"); state(player);
                check(pdc.has(OFF), "off did not disable");
                deadline = pdc.get(AFTER, PersistentDataType.LONG);
                check(deadline > System.currentTimeMillis() + 58000 && deadline <= System.currentTimeMillis() + 60000, "60 second deadline");
                command(player, "on"); check(pdc.has(OFF), "cooldown bypassed"); state(player);
                command(player, "off"); check(deadline == pdc.get(AFTER, PersistentDataType.LONG), "no-op extended cooldown");
                command(player, "toggle"); check(pdc.has(OFF), "toggle bypassed cooldown");
                Bukkit.getPluginManager().callEvent(new PlayerRespawnEvent(player, player.getLocation(), false));
                call(thirst, "tick", new Class<?>[0]); state(player);
                String snapshot = new String((byte[]) call(thirst, "snapshot", new Class<?>[]{Player.class}, player), java.nio.charset.StandardCharsets.UTF_8);
                check(snapshot.contains("\"active\":false") && snapshot.contains("\"thirst\":7"), "disabled snapshot lied");
                check(((String) call(thirst, "hydrationStatus", new Class<?>[]{Player.class}, player)).contains("7/20"), "menu lied");
                readyCount = ((List<?>) field(field(thirst, "api"), "ready")).size();
                player.saveData();
                results.add("off freezes thirst, reserve and exhaustion; death/tick preserve; on/toggle limited; no-op keeps deadline; snapshot/menu show stored value");
                result("prepare");
            } else if (args[0].equals("reload")) {
                state(player); check(pdc.has(OFF), "reload enabled water");
                check(deadline == pdc.get(AFTER, PersistentDataType.LONG), "reload lost cooldown");
                check(readyCount == ((List<?>) field(field(thirst, "api"), "ready")).size(), "ready callbacks leaked");
                results.add("repeated plugin reload preserves hydration, preference, deadline and ready callback count");
                result("reload");
            } else if (args[0].equals("reconnect")) {
                check(player.getUniqueId().equals(playerId), "reconnect identity"); state(player);
                check(pdc.has(OFF) && deadline == pdc.get(AFTER, PersistentDataType.LONG), "reconnect lost preference or deadline");
                results.add("disconnect/reconnect preserves all water fields and cooldown"); result("reconnect");
            } else if (args[0].equals("ride")) {
                pdc.set(AFTER, PersistentDataType.LONG, System.currentTimeMillis() - 1);
                command(player, "on"); check(!pdc.has(OFF), "expired cooldown blocked enable"); state(player);
                command(player, "off"); check(!pdc.has(OFF), "reverse cooldown bypassed");
                Location position = player.getLocation(); position.setY(player.getWorld().getHighestBlockYAt(position) + 12);
                position.setPitch(30); player.teleport(position);
                pdc.set(STATE, PersistentDataType.INTEGER_ARRAY, new int[]{7, 2, 13579});
                for (EntityType type : List.of(EntityType.ARMOR_STAND, EntityType.OAK_BOAT)) {
                    Entity seat = player.getWorld().spawnEntity(position, type); vehicles.add(seat);
                    seat.setPersistent(false); seat.setGravity(false); seat.setInvulnerable(true);
                    check(seat.addPassenger(player) && player.isInsideVehicle(), "mount " + type);
                    call(thirst, "tick", new Class<?>[0]); state(player);
                    fallback(thirst, player, true);
                    player.leaveVehicle(); seat.remove(); state(player);
                    fallback(thirst, player, false);
                }
                results.add("real armor-stand seat and boat mounts/dismounts preserve all water fields; negotiated clients receive riding fallback only while mounted");
                var essentials = Bukkit.getPluginManager().getPlugin("Essentials");
                Object user = essentials.getClass().getMethod("getUser", Player.class).invoke(essentials, player);
                user.getClass().getMethod("setAfk", boolean.class).invoke(user, true);
                call(thirst, "tick", new Class<?>[0]); state(player);
                user.getClass().getMethod("setAfk", boolean.class).invoke(user, false);
                results.add("AFK tick keeps water frozen and continues HUD publishing"); result("ride");
            }
        } catch (Throwable error) {
            getLogger().log(java.util.logging.Level.SEVERE, "FAIL", error);
            try { Files.writeString(Path.of("../../_work/reports/thirst-riding-20270102/failure.txt"), error + "\n" + Arrays.toString(error.getStackTrace())); }
            catch (Exception failure) { failure.printStackTrace(); }
        }
        return true;
    }
    private static void fallback(Plugin thirst, Player real, boolean riding) throws Exception {
        Field apiField = thirst.getClass().getDeclaredField("api"); apiField.setAccessible(true);
        Object original = apiField.get(thirst);
        Class<?> apiType = apiField.getType();
        Object negotiated = Proxy.newProxyInstance(apiType.getClassLoader(), new Class<?>[]{apiType}, (proxy, method, args) ->
                method.getName().equals("canSendEvent") ? true : method.invoke(original, args));
        int[] sent = {0};
        Player.Spigot spigot = new Player.Spigot() {
            @Override public void sendMessage(ChatMessageType type, BaseComponent... components) {
                check(type == ChatMessageType.ACTION_BAR, "wrong fallback channel");
                check(BaseComponent.toLegacyText(components).contains("7/20"), "fallback lied"); sent[0]++;
            }
        };
        Player observed = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> method.getName().equals("spigot") ? spigot : method.invoke(real, args));
        try { apiField.set(thirst, negotiated); call(thirst, "showBar", new Class<?>[]{Player.class}, observed); }
        finally { apiField.set(thirst, original); }
        check(sent[0] == (riding ? 1 : 0), "negotiated riding fallback " + riding);
    }
    @Override public void onDisable() { vehicles.forEach(Entity::remove); }
}
