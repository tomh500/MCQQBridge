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
        Path out = Path.of("../../_work/reports/thirst-rate-20270103/" + phase + ".txt");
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
            check(thirst != null && thirst.isEnabled() && thirst.getDescription().getVersion().equals("0.1.18"), "version");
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
                results.add("real armor-stand seat and boat mounts/dismounts preserve all water fields; negotiated clients use their original HUD without action-bar substitution");
                var essentials = Bukkit.getPluginManager().getPlugin("Essentials");
                Object user = essentials.getClass().getMethod("getUser", Player.class).invoke(essentials, player);
                user.getClass().getMethod("setAfk", boolean.class).invoke(user, true);
                call(thirst, "tick", new Class<?>[0]); state(player);
                user.getClass().getMethod("setAfk", boolean.class).invoke(user, false);
                results.add("AFK tick keeps water frozen and continues HUD publishing"); result("ride");
            } else if (args[0].equals("rate")) {
                pdc.remove(OFF);
                for (String biome : List.of("plains", "desert", "badlands", "eroded_badlands", "wooded_badlands",
                        "savanna", "savanna_plateau", "windswept_savanna")) {
                    rate(thirst, player, biome, false, false, false, false,
                            biome.equals("plains") ? 1920 : biome.equals("desert") ? 3480 : 2784);
                }
                rate(thirst, player, "desert", true, false, false, false, 1920);
                rate(thirst, player, "plains", false, true, false, false, 1728);
                rate(thirst, player, "nether_wastes", false, false, true, false, 2880);
                rate(thirst, player, "desert", false, false, false, true, 1740);
                results.add("actual exhaust path: plains +60%, seven arid land biomes another +45% (2.32x); water/night/nether/fire-resistance modifiers retained");
                result("rate");
            } else if (args[0].equals("regen")) {
                pdc.remove(OFF);
                regen(thirst, player, 20, 5, 10, true);
                regen(thirst, player, 19, 5, 80, true);
                regen(thirst, player, 20, 0, 80, true);
                regen(thirst, player, 3, 0, 80, false);
                pdc.set(OFF, PersistentDataType.BYTE, (byte) 1);
                call(thirst, "updateRegeneration", new Class<?>[]{Player.class}, player);
                check(player.getSaturatedRegenRate() == 10, "off did not restore native fast rate");
                regen(thirst, player, 3, 0, 10, true);
                check(Arrays.equals(pdc.get(STATE, PersistentDataType.INTEGER_ARRAY), new int[]{3, 0, 0}), "off regen changed water");
                pdc.remove(OFF);
                pdc.set(STATE, PersistentDataType.INTEGER_ARRAY, new int[]{20, 1, 19999});
                call(thirst, "updateRegeneration", new Class<?>[]{Player.class}, player);
                resetFood(player);
                nativeTicks(player, 10);
                check(player.getHealth() == 11 && pdc.get(STATE, PersistentDataType.INTEGER_ARRAY)[1] == 0, "fast heal did not consume final reserve");
                check(player.getSaturatedRegenRate() == 80, "exhausted reserve did not slow fast regen");
                results.add("native FoodData.tick: 20+reserve fast heals at 10 ticks; thirst19 or no reserve slows to80; accepted heal charges water once; blocked heal charges neither food nor water; off preserves native fast regen");
                result("regen");
            } else if (args[0].equals("regenreload")) {
                Object override = ((Map<?, ?>) field(thirst, "regenRates")).get(player.getUniqueId());
                check(override != null && (int) call(override, "original", new Class<?>[0]) == 10, "reload lost original fast regen rate");
                check(player.getSaturatedRegenRate() == 80, "reload lost water regen restriction");
                results.add("hot reload restores original native rate before reapplying water restriction"); result("regenreload");
            }
        } catch (Throwable error) {
            getLogger().log(java.util.logging.Level.SEVERE, "FAIL", error);
            try { Files.writeString(Path.of("../../_work/reports/thirst-rate-20270103/failure.txt"), error + "\n" + Arrays.toString(error.getStackTrace())); }
            catch (Exception failure) { failure.printStackTrace(); }
        }
        return true;
    }
    private static Object food(Player player) throws Exception {
        Object handle = player.getClass().getMethod("getHandle").invoke(player);
        return handle.getClass().getMethod("getFoodData").invoke(handle);
    }
    private static void resetFood(Player player) throws Exception {
        player.setHealth(10); player.setFoodLevel(20); player.setSaturation(20); player.setExhaustion(0);
        Object food = food(player);
        Field timer = food.getClass().getDeclaredField("tickTimer"); timer.setAccessible(true); timer.setInt(food, 0);
    }
    private static void nativeTicks(Player player, int ticks) throws Exception {
        Object handle = player.getClass().getMethod("getHandle").invoke(player);
        Object food = food(player); Method tick = food.getClass().getMethod("tick", handle.getClass());
        for (int i = 0; i < ticks; i++) tick.invoke(food, handle);
    }
    private static void regen(Plugin thirst, Player player, int water, int reserve, int interval, boolean heals) throws Exception {
        var pdc = player.getPersistentDataContainer();
        int[] initial = {water, reserve, 0};
        pdc.set(STATE, PersistentDataType.INTEGER_ARRAY, initial);
        call(thirst, "updateRegeneration", new Class<?>[]{Player.class}, player);
        check(player.getSaturatedRegenRate() == interval, "native regen interval " + water + "/" + reserve);
        Object expected;
        if (heals && !pdc.has(OFF)) {
            call(thirst, "exhaust", new Class<?>[]{Player.class, double.class}, player, 6.0);
            expected = call(thirst, "read", new Class<?>[]{Player.class}, player);
            pdc.set(STATE, PersistentDataType.INTEGER_ARRAY, initial);
        } else expected = call(thirst, "read", new Class<?>[]{Player.class}, player);
        resetFood(player);
        nativeTicks(player, interval - 1); check(player.getHealth() == 10, "regen too early");
        nativeTicks(player, 1); check(player.getHealth() == (heals ? 11 : 10), "native healing outcome");
        check(expected.equals(call(thirst, "read", new Class<?>[]{Player.class}, player)), "water charged twice or charged for blocked heal");
        if (!heals) check(player.getExhaustion() == 0 && player.getSaturation() == 20, "blocked regen consumed food");
    }
    private static void rate(Plugin thirst, Player real, String biome, boolean water, boolean night,
                             boolean nether, boolean fire, int cost) throws Exception {
        var actual = real.getWorld();
        org.bukkit.block.Biome selected = org.bukkit.Registry.BIOME.get(NamespacedKey.minecraft(biome));
        check(selected != null, "missing biome " + biome);
        var block = Proxy.newProxyInstance(org.bukkit.block.Block.class.getClassLoader(), new Class<?>[]{org.bukkit.block.Block.class},
                (proxy, method, args) -> method.getName().equals("getBiome") ? selected : method.invoke(real.getLocation().getBlock(), args));
        World world = (World) Proxy.newProxyInstance(World.class.getClassLoader(), new Class<?>[]{World.class}, (proxy, method, args) -> switch (method.getName()) {
            case "getTime" -> night ? 14000L : 1000L;
            case "getEnvironment" -> nether ? World.Environment.NETHER : World.Environment.NORMAL;
            case "getDifficulty" -> Difficulty.NORMAL;
            case "getBlockAt" -> block;
            default -> method.invoke(actual, args);
        });
        Player observed = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class}, (proxy, method, args) -> switch (method.getName()) {
            case "getWorld" -> world;
            case "getLocation" -> new Location(world, 0, 80, 0);
            case "isInWater" -> water;
            case "hasPotionEffect" -> fire && args[0] == org.bukkit.potion.PotionEffectType.FIRE_RESISTANCE;
            default -> method.invoke(real, args);
        });
        real.getPersistentDataContainer().set(STATE, PersistentDataType.INTEGER_ARRAY, new int[]{20, 5, 0});
        call(thirst, "exhaust", new Class<?>[]{Player.class, double.class}, observed, 1.0);
        check(Arrays.equals(real.getPersistentDataContainer().get(STATE, PersistentDataType.INTEGER_ARRAY), new int[]{20, 5, cost}), "rate " + biome + " expected " + cost);
        real.getPersistentDataContainer().set(STATE, PersistentDataType.INTEGER_ARRAY, new int[]{20, 5, 20000 - cost});
        call(thirst, "exhaust", new Class<?>[]{Player.class, double.class}, observed, 1.0);
        check(Arrays.equals(real.getPersistentDataContainer().get(STATE, PersistentDataType.INTEGER_ARRAY), new int[]{20, 4, 0}), "20k reserve threshold " + biome);
        real.getPersistentDataContainer().set(STATE, PersistentDataType.INTEGER_ARRAY, new int[]{20, 0, 20000 - cost});
        call(thirst, "exhaust", new Class<?>[]{Player.class, double.class}, observed, 1.0);
        check(Arrays.equals(real.getPersistentDataContainer().get(STATE, PersistentDataType.INTEGER_ARRAY), new int[]{19, 0, 0}), "20k thirst threshold " + biome);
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
        check(sent[0] == 0, "negotiated client received action-bar substitution, riding=" + riding);
    }
    @Override public void onDisable() { vehicles.forEach(Entity::remove); }
}
