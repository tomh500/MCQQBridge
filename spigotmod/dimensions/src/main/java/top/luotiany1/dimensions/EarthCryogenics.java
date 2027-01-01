package top.luotiany1.dimensions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.TimeSkipEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import top.luotiany1.dimensions.EarthFluidMenu.Option;

final class EarthCryogenics implements Listener {
    private static final String ID = "cryogenic_chamber";
    private static final int REST = 100, COOLDOWN = 6000;
    private final DimensionPlugin plugin;
    private final NamespacedKey lastRest;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private record Session(Block base, long started) {}

    EarthCryogenics(DimensionPlugin plugin) {
        this.plugin = plugin;
        lastRest = new NamespacedKey(plugin, "cryogenic_last_rest");
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5, 5);
    }

    private static boolean clear(Block base) {
        return base.getY() + 2 < base.getWorld().getMaxHeight()
                && base.getRelative(BlockFace.UP).isEmpty() && base.getRelative(BlockFace.UP, 2).isEmpty();
    }

    private static boolean allowed(Player player) {
        return player != null && player.isOnline() && !player.isDead() && !player.isSleeping()
                && !player.isInsideVehicle() && !player.isGliding()
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.CREATIVE)
                && DimensionPlugin.canPlay(player);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (!event.canBuild() || !ID.equals(plugin.earthId(event.getItemInHand()))) return;
        if (!DimensionPlugin.canPlay(event.getPlayer()) || !clear(event.getBlockPlaced())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("低温仓上方需要两格净空。");
        }
    }

    static int remaining(int now, Integer previous) {
        if (previous == null || previous > now || previous < 0) return 0;
        return Math.max(0, COOLDOWN - (now - previous));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void enter(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.useInteractedBlock() == Event.Result.DENY || event.useItemInHand() == Event.Result.DENY) return;
        Player player = event.getPlayer();
        Block base = event.getClickedBlock();
        if (player.isSneaking() || !ID.equals(plugin.earthBlocks().idAt(base))) return;
        event.setCancelled(true);
        if (!allowed(player) || sessions.containsKey(player.getUniqueId())) return;
        if (!plugin.earthWorld(base.getWorld()) && !plugin.isLunar(base.getWorld())) {
            player.sendMessage("此处无法使用低温仓。");
            return;
        }
        if (player.getInventory().getItemInMainHand().getType().isAir()) {
            panel(new EarthFluidMenu(plugin, player, base, ID));
        } else rest(player, base);
    }

    private int cooldown(Player player) {
        return remaining(player.getStatistic(Statistic.PLAY_ONE_MINUTE),
                player.getPersistentDataContainer().get(lastRest, PersistentDataType.INTEGER));
    }

    static String info(boolean clear, boolean occupied, int cooldown) {
        return "舱位 · " + (occupied ? "已占用" : "空闲") + (clear ? " · 净空正常" : " · 上方需两格净空")
                + "\n个人冷却 · " + Math.ceilDiv(cooldown, 20) + " 秒\n"
                + "休眠 " + REST / 20 + " 秒可恢复 5 点生命值\n"
                + "无需材料，保持静止，潜行退出";
    }

    private boolean occupied(Block base) {
        return sessions.values().stream().anyMatch(s -> base.equals(s.base()));
    }

    private void panel(EarthFluidMenu menu) {
        var player = menu.player();
        var base = menu.block();
        menu.open("低温仓", info(clear(base), occupied(base), cooldown(player)),
                new Option(Material.WHITE_BED, "进入休眠", () -> rest(player, base)),
                new Option(Material.CLOCK, "刷新状态", () -> panel(menu)));
    }

    private void rest(Player player, Block base) {
        if (!allowed(player) || player.isSneaking() || sessions.containsKey(player.getUniqueId())
                || !plugin.earthWorld(base.getWorld()) && !plugin.isLunar(base.getWorld())) return;
        int cooldown = cooldown(player);
        if (cooldown > 0) {
            player.sendMessage("低温休眠冷却中，还需 " + Math.ceilDiv(cooldown, 20) + " 秒。");
            return;
        }
        if (!clear(base) || occupied(base)) {
            player.sendMessage("低温仓已占用，或上方没有两格净空。");
            return;
        }
        var inside = base.getLocation().add(.5, 1, .5);
        inside.setDirection(player.getLocation().getDirection());
        if (player.getLocation().distanceSquared(inside) > 36 || !player.teleport(inside)) return;
        sessions.put(player.getUniqueId(), new Session(base, base.getWorld().getGameTime()));
        player.sendMessage("已进入低温仓。保持静止 5 秒，潜行可提前退出。");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void hurt(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && event.getFinalDamage() > 0) cancel(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void move(PlayerTeleportEvent event) { cancel(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) { sessions.remove(event.getPlayer().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void broken(BlockBreakEvent event) {
        sessions.values().removeIf(session -> session.base().equals(event.getBlock()));
    }

    private void cancel(Player player) {
        if (sessions.remove(player.getUniqueId()) != null) player.sendMessage("低温休眠已中断。");
    }

    private boolean valid(Player player, Block base) {
        return allowed(player) && !player.isSneaking() && player.getWorld() == base.getWorld()
                && base.getWorld().isChunkLoaded(base.getX() >> 4, base.getZ() >> 4)
                && player.getLocation().distanceSquared(base.getLocation().add(.5, 1, .5)) < .25
                && clear(base) && ID.equals(plugin.earthBlocks().idAt(base));
    }

    private void tick() {
        if (sessions.isEmpty()) return;
        for (UUID id : List.copyOf(sessions.keySet())) {
            var session = sessions.get(id);
            if (session == null) continue;
            Player player = Bukkit.getPlayer(id);
            if (player == null) {
                sessions.remove(id);
                continue;
            }
            if (!valid(player, session.base())) {
                cancel(player);
                continue;
            }
            World world = player.getWorld();
            world.spawnParticle(Particle.SNOWFLAKE, player.getLocation().add(0, 1, 0), 6, .35, .6, .35, .01);
            if (world.getGameTime() - session.started() < REST) continue;
            if (plugin.earthWorld(world)) skipNight(world);
            if (!sessions.remove(id, session) || !valid(player, session.base())) continue;
            player.getPersistentDataContainer().set(lastRest, PersistentDataType.INTEGER,
                    player.getStatistic(Statistic.PLAY_ONE_MINUTE));
            var heal = new EntityRegainHealthEvent(player, 5, EntityRegainHealthEvent.RegainReason.CUSTOM);
            Bukkit.getPluginManager().callEvent(heal);
            if (!heal.isCancelled() && allowed(player) && heal.getAmount() > 0) {
                player.setHealth(Math.min(player.getAttribute(Attribute.MAX_HEALTH).getValue(),
                        player.getHealth() + heal.getAmount()));
            }
            player.sendMessage("低温休眠完成。");
        }
    }

    static boolean enough(int eligible, int resting, int percent) {
        return eligible > 0 && resting > 0 && resting * 100L >= (long) eligible * percent;
    }

    static long untilMorning(long time) {
        return time >= 12542 && time < 23460 ? 24000 - time : 0;
    }

    private void skipNight(World world) {
        long skipTicks = untilMorning(world.getTime());
        if (skipTicks == 0 || !Boolean.TRUE.equals(world.getGameRuleValue(GameRule.ADVANCE_TIME))) return;
        int eligible = 0, resting = 0;
        for (var player : world.getPlayers()) {
            if (player.isSleepingIgnored() || player.getGameMode() == GameMode.SPECTATOR) continue;
            eligible++;
            var session = sessions.get(player.getUniqueId());
            if ((player.isSleeping() && player.getSleepTicks() >= REST)
                    || (session != null && valid(player, session.base()))) resting++;
        }
        Integer percent = world.getGameRuleValue(GameRule.PLAYERS_SLEEPING_PERCENTAGE);
        if (!enough(eligible, resting, percent == null ? 100 : percent)) return;
        var skip = new TimeSkipEvent(world, TimeSkipEvent.SkipReason.NIGHT_SKIP, skipTicks);
        Bukkit.getPluginManager().callEvent(skip);
        if (!skip.isCancelled() && skip.getSkipAmount() > 0) world.setFullTime(world.getFullTime() + skip.getSkipAmount());
    }
}
