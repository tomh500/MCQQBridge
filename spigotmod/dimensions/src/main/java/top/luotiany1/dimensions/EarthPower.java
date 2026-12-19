package top.luotiany1.dimensions;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Resolve on demand so broken wires and unloaded chunks never continue to conduct. */
final class EarthPower implements Listener {
    private static final BlockFace[] SIDES = {BlockFace.DOWN, BlockFace.UP, BlockFace.NORTH,
            BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST};
    private static final int MAX_WIRES = 256;
    private static final String GENERATOR = "coal_generator";
    private final DimensionPlugin plugin;

    EarthPower(DimensionPlugin plugin) { this.plugin = plugin; }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        new EarthSolar(plugin).register();
    }

    static int tier(String id) {
        if (id == null) return 0;
        return switch (id) {
            case "aluminum_wire", "sealed_aluminum_wire", "power_conductor", "walkway_power_bus" -> 1;
            case "heavy_aluminum_wire", "sealed_heavy_aluminum_wire" -> 2;
            default -> 0;
        };
    }

    static int capacity(String id) {
        if (EarthSolar.panel(id)) return EarthSolar.advanced(id) ? 30000 : 16000;
        if ("energy_storage_module".equals(id)) return 500000;
        if ("energy_storage_cluster".equals(id)) return 2500000;
        return 0;
    }

    record Grid<T>(List<T> sources, int tier, int wires) {}

    static <T> Grid<T> trace(T origin, Function<T, List<T>> neighbours, Function<T, String> identify) {
        return trace(origin, neighbours, identify, EarthPower::tier, id -> GENERATOR.equals(id) || capacity(id) > 0);
    }

    static <T> Grid<T> trace(T origin, Function<T, List<T>> neighbours, Function<T, String> identify,
                             ToIntFunction<String> conductorTier, Predicate<String> source) {
        var todo = new ArrayDeque<T>();
        var seen = new HashSet<T>();
        var sources = new ArrayList<T>();
        int wires = 0, tier = 2;
        todo.add(origin);
        seen.add(origin);
        while (!todo.isEmpty()) {
            for (T node : neighbours.apply(todo.remove())) {
                if (!seen.add(node)) continue;
                String id = identify.apply(node);
                int conductor = conductorTier.applyAsInt(id);
                if (conductor != 0) {
                    if (++wires > MAX_WIRES) return new Grid<>(List.of(), 0, wires);
                    tier = Math.min(tier, conductor);
                    todo.add(node);
                } else if (source.test(id)) sources.add(node);
            }
        }
        return new Grid<>(sources, tier, wires);
    }

    static List<Block> neighbours(Block block) {
        var world = block.getWorld();
        var result = new ArrayList<Block>(6);
        for (var side : SIDES) {
            int y = block.getY() + side.getModY();
            if (y < world.getMinHeight() || y >= world.getMaxHeight()
                    || !world.isChunkLoaded((block.getX() + side.getModX()) >> 4,
                    (block.getZ() + side.getModZ()) >> 4)) continue;
            var next = block.getRelative(side);
            if (world.getWorldBorder().isInside(next.getLocation())) result.add(next);
        }
        return result;
    }

    record Source(int available, IntConsumer save) {}

    // Machines settle whole recipes. Commit withdrawals only once the aggregate can pay.
    static int withdraw(List<Source> sources, int min, int max) {
        if (min <= 0 || max < min) return 0;
        int total = 0;
        for (var source : sources) {
            total += Math.min(max - total, source.available);
            if (total == max) break;
        }
        if (total < min) return 0;
        int left = total;
        for (var source : sources) {
            int used = Math.min(left, source.available);
            if (used > 0) source.save.accept(source.available - used);
            left -= used;
            if (left == 0) break;
        }
        return total;
    }

    static int draw(DimensionPlugin plugin, Block origin, int min, int max) {
        return draw(plugin, origin, min, max, false);
    }

    private static int draw(DimensionPlugin plugin, Block origin, int min, int max, boolean generatorsOnly) {
        var grid = trace(origin, EarthPower::neighbours, plugin.earthBlocks()::idAt);
        var sources = new ArrayList<Source>();
        for (var source : grid.sources) {
            String id = plugin.earthBlocks().idAt(source);
            if (GENERATOR.equals(id)) {
                var state = EarthFluids.read(plugin, source, true);
                sources.add(new Source(state.energy, remaining -> {
                    state.energy = remaining;
                    EarthFluids.save(plugin, source, state);
                }));
            } else if ((!generatorsOnly || EarthSolar.panel(id)) && capacity(id) > 0) {
                sources.add(new Source(stored(plugin, source, capacity(id)), remaining -> store(plugin, source, remaining)));
            }
        }
        return withdraw(sources, min, max);
    }

    private static NamespacedKey key(DimensionPlugin plugin, Block block) {
        int pos = block.getY() << 8 | (block.getX() & 15) << 4 | block.getZ() & 15;
        return new NamespacedKey(plugin, "earth_storage_v1/" + pos);
    }

    static boolean highPower(DimensionPlugin plugin, Block origin, int amount) {
        return highPower(plugin, origin, amount, false);
    }

    static boolean drawHighPower(DimensionPlugin plugin, Block origin, int amount) {
        return highPower(plugin, origin, amount, true);
    }

    private static boolean highPower(DimensionPlugin plugin, Block origin, int amount, boolean consume) {
        var grid = trace(origin, EarthPower::neighbours, plugin.earthBlocks()::idAt);
        if (grid.tier != 2) return false;
        for (var source : grid.sources) {
            String id = plugin.earthBlocks().idAt(source);
            if (EarthSolar.advanced(id) || "energy_storage_cluster".equals(id)) {
                int reserve = stored(plugin, source, capacity(id));
                if (reserve < amount) continue;
                if (consume) store(plugin, source, reserve - amount);
                return true;
            }
        }
        return false;
    }

    static int stored(DimensionPlugin plugin, Block block, int capacity) {
        var data = block.getChunk().getPersistentDataContainer();
        return Math.clamp(data.getOrDefault(key(plugin, block), PersistentDataType.INTEGER, 0), 0, capacity);
    }

    static void store(DimensionPlugin plugin, Block block, int value) {
        var data = block.getChunk().getPersistentDataContainer();
        if (value == 0) data.remove(key(plugin, block));
        else data.set(key(plugin, block), PersistentDataType.INTEGER, value);
    }

    static int charge(DimensionPlugin plugin, ItemStack item) {
        String id = plugin.earthId(item);
        if ("legacy_battery_empty".equals(id)) return 0;
        if ("legacy_battery_full".equals(id)) return EarthFluids.BATTERY;
        if (!"core_battery".equals(id) || item.getAmount() != 1) return -1;
        int value = item.getItemMeta().getPersistentDataContainer().getOrDefault(
                new NamespacedKey(plugin, "battery_gj"), PersistentDataType.INTEGER, -1);
        return value > 0 && value < EarthFluids.BATTERY ? value : -1;
    }

    static ItemStack battery(DimensionPlugin plugin, int charge) {
        if (charge == 0) return plugin.earthItem("legacy_battery_empty", 1);
        if (charge == EarthFluids.BATTERY) return plugin.earthItem("legacy_battery_full", 1);
        if (charge < 0 || charge > EarthFluids.BATTERY) throw new IllegalArgumentException("Invalid battery charge");
        var item = plugin.earthItem("core_battery", 1);
        var meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "battery_gj"), PersistentDataType.INTEGER, charge);
        meta.setLore(List.of("电量 " + charge + " / 15000 gJ"));
        meta.setMaxStackSize(1);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (event.canBuild() && capacity(plugin.earthId(event.getItemInHand())) > 0) store(plugin, event.getBlock(), 0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void remove(BlockBreakEvent event) {
        if (capacity(plugin.earthBlocks().idAt(event.getBlock())) > 0) store(plugin, event.getBlock(), 0);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interact(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        var block = event.getClickedBlock();
        String id = plugin.earthBlocks().idAt(block);
        int capacity = capacity(id);
        if (capacity == 0 && tier(id) == 0) return;
        var player = event.getPlayer();
        var held = player.getInventory().getItemInMainHand();
        int charge = charge(plugin, held);
        if (charge < 0 && !held.getType().isAir()) return;
        event.setCancelled(true);
        if (player.getGameMode() == GameMode.SPECTATOR || !DimensionPlugin.canPlay(player)) return;
        show(player, block, id);
    }

    private void show(Player player, Block block, String id) {
        int capacity = capacity(id);
        int energy = stored(plugin, block, capacity);
        int charge = charge(plugin, player.getInventory().getItemInMainHand());
        var grid = trace(block, EarthPower::neighbours, plugin.earthBlocks()::idAt);
        var menu = new EarthUtilityMenu();
        boolean wire = capacity == 0;
        boolean panel = EarthSolar.panel(id);
        boolean supply = wire ? !grid.sources.isEmpty() : !panel && grid.sources.stream()
                .map(plugin.earthBlocks()::idAt).anyMatch(source -> GENERATOR.equals(source) || EarthSolar.panel(source));
        String info = grid.tier == 0 ? "电网超过导线搜索上限" : "电网 " + (wire ? Math.min(tier(id), grid.tier) : grid.tier)
                + " 级 · 导线 " + (grid.wires + (wire ? 1 : 0)) + " · 外接电源 " + grid.sources.size();
        if (!wire) info += "\n储能槽 " + energy + " / " + capacity + " gJ";
        if (panel) {
            int output = plugin.earthWorld(block.getWorld()) && energy < capacity ? EarthSolar.output(block, id) : 0;
            info += "\n输入 日照 " + output + " gJ/t · 输出 电网或主手电池";
        } else if (wire) {
            info += "\n输入 电网 · 输出 主手电池或用电设备";
        } else {
            info += "\n输入 发电机、光伏板或电池\n输出 电网或主手电池";
            if (energy < capacity && supply) {
                menu.add("从发电设备补充储能", Material.REDSTONE_BLOCK, () -> {
                    int before = stored(plugin, block, capacity);
                    int taken = draw(plugin, block, 1, capacity - before, true);
                    store(plugin, block, before + taken);
                    player.sendMessage("已补充 " + taken + " gJ。");
                    show(player, block, id);
                });
            }
            if (charge > 0 && energy < capacity) {
                menu.add("电池放电至储能槽", Material.REDSTONE, () -> transfer(player, block, id, true));
            }
        }
        info += "\n主手槽 " + (charge < 0 ? "未放入电池" : charge + " / " + EarthFluids.BATTERY + " gJ");
        if (charge >= 0 && charge < EarthFluids.BATTERY && (energy > 0 || supply)) {
            menu.add("为主手电池充电", Material.LIGHTNING_ROD, () -> transfer(player, block, id, false));
        }
        menu.open(plugin, player, block, id, info, () -> show(player, block, id));
    }

    static int exchangeAmount(int charge, int energy, int capacity, boolean discharge) {
        if (charge < 0 || charge > EarthFluids.BATTERY || energy < 0 || energy > capacity) return 0;
        return discharge ? Math.min(charge, capacity - energy) : Math.min(energy, EarthFluids.BATTERY - charge);
    }

    private void transfer(Player player, Block block, String id, boolean discharge) {
        int charge = charge(plugin, player.getInventory().getItemInMainHand());
        if (charge < 0) return;
        int capacity = capacity(id);
        int energy = stored(plugin, block, capacity);
        if (capacity == 0) {
            int taken = draw(plugin, block, 1, EarthFluids.BATTERY - charge);
            if (taken > 0) EarthFluids.exchange(player, battery(plugin, charge + taken));
            else player.sendMessage("电网暂无可用电量。");
        } else if (discharge) {
            int input = exchangeAmount(charge, energy, capacity, true);
            if (input > 0) EarthFluids.exchange(player, battery(plugin, charge - input));
            store(plugin, block, energy + input);
        } else {
            if (!EarthSolar.panel(id) && energy < capacity) energy += draw(plugin, block, 1, capacity - energy, true);
            int output = exchangeAmount(charge, energy, capacity, false);
            if (output > 0) EarthFluids.exchange(player, battery(plugin, charge + output));
            else player.sendMessage("储能槽暂无可用电量。");
            store(plugin, block, energy - output);
        }
        show(player, block, id);
    }
}
