package top.luotiany1.dimensions;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import top.luotiany1.dimensions.EarthFluidMenu.Option;

final class EarthElectrolyzer implements Listener {
    static final String ID = "water_electrolyzer";
    private static final String VALVE = "asteroids_atmospheric_valve";
    private static final int CAPACITY = 4000, POWER = 120, BUFFER = 15000;
    private final DimensionPlugin plugin;
    private final LinkedHashSet<Block> running = new LinkedHashSet<>();
    private record Vent(UUID player, boolean oxygen, long tick) {}
    private final HashMap<Block, Vent> vents = new HashMap<>();
    private static EarthElectrolyzer active;

    EarthElectrolyzer(DimensionPlugin plugin) { this.plugin = plugin; }

    void register() {
        active = this;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (var world : Bukkit.getWorlds()) for (var chunk : world.getLoadedChunks()) restore(chunk);
        Bukkit.getScheduler().runTaskTimer(plugin, this::step, 10, 10);
    }

    static final class State {
        long tick;
        int water, oxygen, hydrogen, energy;
        boolean fast, paused;

        State(long now) { tick = now; }

        static State decode(long[] data, long now) {
            if (data == null || data.length != 7) return new State(now);
            var state = new State(Math.clamp(data[0], 0, now));
            state.water = Math.clamp(data[1], 0, CAPACITY);
            state.oxygen = Math.clamp(data[2], 0, CAPACITY);
            state.hydrogen = Math.clamp(data[3], 0, CAPACITY);
            state.energy = Math.clamp(data[4], 0, BUFFER);
            state.fast = data[5] == 1;
            state.paused = data[6] == 1;
            state.process(now);
            return state;
        }

        long[] encode() {
            return new long[]{tick, water, oxygen, hydrogen, energy, fast ? 1 : 0, paused ? 1 : 0};
        }

        boolean fill() {
            if (water > CAPACITY - 1000) return false;
            water += 1000;
            return true;
        }

        int remaining() {
            if (paused) return 0;
            // The original machine keeps running with one full outlet, discarding that gas.
            return Math.min(water, Math.max(Math.ceilDiv(CAPACITY - oxygen, 2),
                    Math.ceilDiv(CAPACITY - hydrogen, 4)));
        }

        void process(long now) {
            int period = fast ? 2 : 3;
            int available = Math.min(remaining(), energy / (POWER * period));
            int cycles = Math.clamp((now - tick) / period, 0, available);
            oxygen = Math.min(CAPACITY, oxygen + cycles * 2);
            hydrogen = Math.min(CAPACITY, hydrogen + cycles * 4);
            water -= cycles;
            energy -= cycles * POWER * period;
            tick = cycles == available ? now : tick + (long) cycles * period;
        }

        int drain(boolean oxygenOutlet, int request) {
            int taken = Math.clamp(request, 0, Math.min(500, oxygenOutlet ? oxygen : hydrogen));
            if (oxygenOutlet) oxygen -= taken;
            else hydrogen -= taken;
            return taken;
        }
    }

    private static int position(Block block) {
        return block.getY() << 8 | (block.getX() & 15) << 4 | block.getZ() & 15;
    }

    private static NamespacedKey key(DimensionPlugin plugin, Block block) {
        return new NamespacedKey(plugin, "earth_electrolyzer/" + position(block));
    }

    private NamespacedKey index() { return new NamespacedKey(plugin, "earth_electrolyzers"); }

    private void remember(Block block, boolean add) {
        var data = block.getChunk().getPersistentDataContainer();
        var positions = data.getOrDefault(index(), PersistentDataType.INTEGER_ARRAY, new int[0]);
        int pos = position(block);
        var stream = java.util.Arrays.stream(positions).filter(value -> value != pos);
        if (add) stream = java.util.stream.IntStream.concat(stream, java.util.stream.IntStream.of(pos));
        int[] updated = stream.toArray();
        if (updated.length > 0) data.set(index(), PersistentDataType.INTEGER_ARRAY, updated);
        else data.remove(index());
    }

    @EventHandler
    public void load(ChunkLoadEvent event) { restore(event.getChunk()); }

    private void restore(Chunk chunk) {
        var list = chunk.getPersistentDataContainer().get(index(), PersistentDataType.INTEGER_ARRAY);
        if (list == null) return;
        for (int pos : list) {
            int y = pos >> 8;
            if (y >= chunk.getWorld().getMinHeight() && y < chunk.getWorld().getMaxHeight()) {
                running.add(chunk.getBlock((pos >> 4) & 15, y, pos & 15));
            }
        }
    }

    private static State read(DimensionPlugin plugin, Block block) {
        return State.decode(block.getChunk().getPersistentDataContainer().get(key(plugin, block),
                PersistentDataType.LONG_ARRAY), block.getWorld().getGameTime());
    }

    private static void save(DimensionPlugin plugin, Block block, State state) {
        block.getChunk().getPersistentDataContainer().set(key(plugin, block),
                PersistentDataType.LONG_ARRAY, state.encode());
    }

    static int drawOxygen(DimensionPlugin plugin, Block block, int request) {
        return draw(plugin, block, request, true);
    }

    static int drawHydrogen(DimensionPlugin plugin, Block block, int request) {
        return draw(plugin, block, request, false);
    }

    private static boolean valid(DimensionPlugin plugin, Block block) {
        return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                && block.getWorld().getWorldBorder().isInside(block.getLocation())
                && ID.equals(plugin.earthBlocks().idAt(block));
    }

    private static int draw(DimensionPlugin plugin, Block block, int request, boolean oxygen) {
        if (request <= 0 || !valid(plugin, block)) return 0;
        var state = read(plugin, block);
        int taken = state.drain(oxygen, request);
        if (taken > 0) save(plugin, block, state);
        if (active != null && active.plugin == plugin && state.remaining() > 0) active.running.add(block);
        return taken;
    }

    private void update(Block block, State state) {
        int remaining = state.remaining();
        if (remaining > 0 && state.energy < POWER * (state.fast ? 2 : 3)) {
            int high = Math.min(BUFFER, remaining * POWER * 2) - state.energy;
            if (high > 0 && EarthPower.drawHighPower(plugin, block, high)) {
                state.fast = true;
                state.energy += high;
            } else {
                state.fast = false;
                int need = Math.min(BUFFER, remaining * POWER * 3) - state.energy;
                state.energy += EarthPower.draw(plugin, block, 1, need);
            }
        }
        if (remaining > 0 || vents.containsKey(block)) running.add(block);
        else running.remove(block);
        save(plugin, block, state);
    }

    private void step() {
        // Settle elapsed ticks in batches. Never search power networks from an oxygen network walk.
        for (int i = Math.min(4, running.size()); i > 0; i--) {
            var block = running.removeFirst();
            if (!valid(plugin, block)) {
                vents.remove(block);
                continue;
            }
            var state = read(plugin, block);
            var vent = vents.remove(block);
            if (vent != null) {
                var player = Bukkit.getPlayer(vent.player);
                if (player != null && player.getWorld() == block.getWorld() && DimensionPlugin.canPlay(player)
                        && player.getGameMode() != GameMode.SPECTATOR
                        && player.getLocation().distanceSquared(block.getLocation()) <= 36
                        && VALVE.equals(plugin.earthId(player.getInventory().getItemInMainHand()))) {
                    long now = block.getWorld().getGameTime();
                    state.drain(vent.oxygen, 4 * Math.clamp(now - vent.tick, 0, 125));
                    vents.put(block, new Vent(vent.player, vent.oxygen, now));
                }
            }
            update(block, state);
        }
    }

    private void reset(Block block, boolean placed) {
        running.remove(block);
        vents.remove(block);
        remember(block, placed);
        block.getChunk().getPersistentDataContainer().remove(key(plugin, block));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (event.canBuild() && ID.equals(plugin.earthId(event.getItemInHand()))) {
            reset(event.getBlock(), true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void breakMachine(BlockBreakEvent event) {
        if (ID.equals(plugin.earthBlocks().idAt(event.getBlock()))) reset(event.getBlock(), false);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void use(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        var player = event.getPlayer();
        var block = event.getClickedBlock();
        if (!ID.equals(plugin.earthBlocks().idAt(block))) return;
        var held = player.getInventory().getItemInMainHand();
        if (player.isSneaking() && !held.getType().isAir() && held.getType().isBlock()) return;
        event.setCancelled(true);
        if (!DimensionPlugin.canPlay(player) || player.getGameMode() == GameMode.SPECTATOR
                || !block.getWorld().getWorldBorder().isInside(block.getLocation())) return;
        if (held.getType().isAir() && !player.isSneaking()) {
            panel(new EarthFluidMenu(plugin, player, block, ID));
            return;
        }
        var state = read(plugin, block);
        if (VALVE.equals(plugin.earthId(held))) {
            vents.put(block, new Vent(player.getUniqueId(), player.isSneaking(), block.getWorld().getGameTime()));
            player.sendMessage(player.isSneaking() ? "正在排放氧气，切换手持物品停止。" : "正在排放氢气，切换手持物品停止。");
        } else if (held.getType().isAir() && player.isSneaking()) {
            state.paused = !state.paused;
        } else supply(player, state, player.getInventory().getHeldItemSlot());
        update(block, state);
        player.sendMessage("水电解器 · 水 " + state.water + " · 氧 " + state.oxygen + " · 氢 "
                + state.hydrogen + " mB · 储能 " + state.energy + " gJ"
                + (state.paused ? " · 已暂停" : state.fast ? " · 二级供电" : ""));
    }

    private static boolean water(ItemStack item) {
        return item.getType() == Material.WATER_BUCKET && !item.hasItemMeta();
    }

    private void supply(org.bukkit.entity.Player player, State state, int slot) {
        var item = player.getInventory().getItem(slot);
        if (water(item)) {
            if (state.fill()) EarthFluids.exchange(player, slot, new ItemStack(Material.BUCKET));
            return;
        }
        int charge = EarthPower.charge(plugin, item);
        int accepted = Math.min(BUFFER - state.energy, charge);
        if (accepted > 0) {
            state.energy += accepted;
            state.fast = false;
            EarthFluids.exchange(player, slot, EarthPower.battery(plugin, charge - accepted));
        }
    }

    static String info(State s) {
        int period = s.fast ? 2 : 3;
        String status = s.paused ? "已暂停" : s.water == 0 ? "缺水" : s.remaining() == 0 ? "输出已满"
                : s.energy < POWER * period ? "缺电" : "电解中";
        return status + " · 每 " + period + " tick 处理 1 mB 水\n"
                + "输入 · 水桶 " + s.water + " / " + CAPACITY + " mB，返还空桶\n"
                + "供电 · 电池 / 电网 " + s.energy + " / " + BUFFER + " gJ\n"
                + "输出 · 氧 " + s.oxygen + " / " + CAPACITY + " mB · 氢 " + s.hydrogen + " / " + CAPACITY + " mB\n"
                + "单侧满时溢出。持阀右键排氢，潜行排氧";
    }

    private void panel(EarthFluidMenu menu) {
        var state = read(plugin, menu.block());
        update(menu.block(), state);
        var vent = vents.get(menu.block());
        String exhaust = vent == null ? "" : vent.oxygen ? "\n正在排氧" : "\n正在排氢";
        menu.open("水电解器", info(state) + exhaust,
                new Option(Material.WATER_BUCKET, "倒入背包水桶", () -> input(menu, true)),
                new Option(Material.REDSTONE, "从背包电池供电", () -> input(menu, false)),
                new Option(Material.LEVER, state.paused ? "继续电解" : "暂停电解", () -> {
                    var current = read(plugin, menu.block());
                    current.paused = !state.paused;
                    update(menu.block(), current);
                    panel(menu);
                }),
                new Option(Material.CLOCK, "刷新状态", () -> panel(menu)));
    }

    private void input(EarthFluidMenu menu, boolean bucket) {
        int slot = menu.find(item -> bucket ? water(item) : EarthPower.charge(plugin, item) > 0);
        if (slot < 0) menu.player().sendMessage(bucket ? "背包缺少水桶。" : "背包缺少有电的电池。");
        else {
            var state = read(plugin, menu.block());
            supply(menu.player(), state, slot);
            update(menu.block(), state);
        }
        panel(menu);
    }
}
