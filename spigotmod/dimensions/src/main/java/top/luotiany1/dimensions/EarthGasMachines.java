package top.luotiany1.dimensions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import top.luotiany1.dimensions.EarthFluidMenu.Option;

final class EarthGasMachines implements Listener {
    private static final String SYNTH = "methane_synthesizer", LIQUID = "gas_liquefier";
    private static final String CARBON = "mars_carbon_fragments", VALVE = "asteroids_atmospheric_valve";
    private static final String EMPTY = "legacy_liquid_canister_empty";
    private static final int INPUT = 4000, OUTPUT = 2000, ENERGY = 15000;
    private final LinkedHashMap<Block, Long> running = new LinkedHashMap<>();
    private final DimensionPlugin plugin;
    private final NamespacedKey volume;

    EarthGasMachines(DimensionPlugin plugin) {
        this.plugin = plugin;
        volume = new NamespacedKey(plugin, "gas_canister_mb");
    }

    enum Gas {
        HYDROGEN("氢气"), METHANE("甲烷"), OXYGEN("氧气"), NITROGEN("氮气"), AIR("空气");
        final String name;
        Gas(String name) { this.name = name; }
    }

    enum Liquid {
        NONE("空", ""), METHANE("甲烷", "legacy_methane_canister_full"),
        LOX("液氧", "legacy_lox_canister_full"), LN2("液氮", "legacy_ln2_canister_full"),
        FUEL("火箭燃料", "legacy_fuel_canister_full");
        final String name, id;
        Liquid(String name, String id) { this.name = name; this.id = id; }
    }

    static final class State {
        Gas gas;
        int input, energy, carbon, progress;
        boolean paused, intake, fast, working;
        final Liquid[] liquid = {Liquid.NONE, Liquid.NONE};
        final int[] amount = new int[2];

        State(boolean synth) {
            gas = synth ? Gas.HYDROGEN : Gas.METHANE;
            intake = true;
        }

        boolean synth() { return gas == Gas.HYDROGEN; }
        int cost() { return synth() ? 30 : 60; }

        int[] encode() {
            return new int[]{gas.ordinal(), input, energy, carbon, progress, paused ? 1 : 0, intake ? 1 : 0,
                    fast ? 1 : 0, liquid[0].ordinal(), amount[0], liquid[1].ordinal(), amount[1], working ? 1 : 0};
        }

        static State read(boolean synth, int[] a) {
            var state = new State(synth);
            if (a == null || a.length != 13 || a[0] < 0 || a[0] >= Gas.values().length
                    || (a[0] == 0) != synth) return state;
            state.gas = Gas.values()[a[0]];
            state.input = Math.clamp(a[1], 0, INPUT);
            state.energy = Math.clamp(a[2], 0, ENERGY);
            state.carbon = synth ? Math.clamp(a[3], 0, 64 * 40) : 0;
            state.progress = Math.clamp(a[4], 0, 2);
            state.paused = a[5] != 0;
            state.intake = a[6] != 0;
            state.fast = a[7] != 0;
            state.working = a[12] != 0;
            for (int i = 0; i < (synth ? 1 : 2); i++) {
                int type = a[8 + 2 * i];
                int amount = a[9 + 2 * i];
                if (type <= 0 || type >= Liquid.values().length || amount <= 0) continue;
                if ((type == Liquid.METHANE.ordinal()) != synth) continue;
                state.liquid[i] = Liquid.values()[type];
                state.amount[i] = Math.min(amount, OUTPUT);
            }
            return state;
        }

        int drain(int slot, int limit) {
            int taken = Math.clamp(limit, 0, amount[slot]);
            amount[slot] -= taken;
            if (amount[slot] == 0) liquid[slot] = Liquid.NONE;
            return taken;
        }

        private int room(Liquid product) {
            for (int i = synth() ? 0 : 1; i >= 0; i--) {
                if (amount[i] < OUTPUT && (liquid[i] == Liquid.NONE || liquid[i] == product)) return i;
            }
            return -1;
        }

        private Liquid product() {
            return switch (gas) {
                case HYDROGEN -> Liquid.METHANE;
                case METHANE -> Liquid.FUEL;
                case OXYGEN -> Liquid.LOX;
                case NITROGEN, AIR -> Liquid.LN2;
            };
        }

        boolean space() { return room(product()) >= 0 || gas == Gas.AIR && room(Liquid.LOX) >= 0; }
        boolean ready() { return !paused && space() && (synth() ? carbon > 0 && input >= 16 : input >= 2); }

        private void fill(Liquid product, int limit) {
            int slot = room(product);
            if (slot < 0) return;
            int ratio = synth() ? 8 : 2;
            int made = Math.min(Math.min(limit, input / ratio), OUTPUT - amount[slot]);
            if (made == 0) return;
            liquid[slot] = product;
            amount[slot] += made;
            input -= made * ratio;
        }

        void advance(int ticks) {
            working = false;
            while (ticks-- > 0 && ready() && energy >= cost()) {
                working = true;
                energy -= cost();
                if (++progress < (fast ? 2 : 3)) continue;
                progress = 0;
                if (synth()) carbon--;
                fill(product(), synth() || gas == Gas.AIR ? 2 : 3);
                if (gas == Gas.AIR) fill(Liquid.LOX, 1);
            }
        }
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (var world : Bukkit.getWorlds()) for (var chunk : world.getLoadedChunks()) restore(chunk);
        Bukkit.getScheduler().runTaskTimer(plugin, this::step, 1, 1);
    }

    private boolean machine(String id) { return SYNTH.equals(id) || LIQUID.equals(id); }

    private NamespacedKey key(Block block) {
        int pos = (block.getY() << 8) | ((block.getZ() & 15) << 4) | (block.getX() & 15);
        return new NamespacedKey(plugin, "gas_machine_v1/" + pos);
    }

    private State read(Block block, String id) {
        return State.read(SYNTH.equals(id), block.getChunk().getPersistentDataContainer()
                .get(key(block), PersistentDataType.INTEGER_ARRAY));
    }

    private void save(Block block, State state) {
        block.getChunk().getPersistentDataContainer().set(key(block), PersistentDataType.INTEGER_ARRAY, state.encode());
    }

    private void restore(Chunk chunk) {
        var data = chunk.getPersistentDataContainer();
        for (var key : data.getKeys()) {
            if (!key.getNamespace().equals(volume.getNamespace()) || !key.getKey().startsWith(CatalogBlocks.MARKER_PREFIX)
                    || !data.has(key, PersistentDataType.STRING) || !machine(data.get(key, PersistentDataType.STRING))) continue;
            try {
                int pos = Integer.parseInt(key.getKey().substring(CatalogBlocks.MARKER_PREFIX.length()));
                int y = pos >> 8;
                if (y >= chunk.getWorld().getMinHeight() && y < chunk.getWorld().getMaxHeight()) {
                    running.put(chunk.getBlock(pos & 15, y, (pos >> 4) & 15), chunk.getWorld().getGameTime());
                }
            } catch (NumberFormatException ignored) { }
        }
    }

    @EventHandler public void load(ChunkLoadEvent event) { if (!event.isNewChunk()) restore(event.getChunk()); }

    @EventHandler public void unload(ChunkUnloadEvent event) {
        var chunk = event.getChunk();
        running.keySet().removeIf(b -> b.getWorld() == chunk.getWorld() && b.getX() >> 4 == chunk.getX()
                && b.getZ() >> 4 == chunk.getZ());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (!event.canBuild() || !machine(plugin.earthId(event.getItemInHand()))) return;
        var block = event.getBlock();
        block.getChunk().getPersistentDataContainer().remove(key(block));
        running.put(block, block.getWorld().getGameTime());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void remove(BlockBreakEvent event) {
        var block = event.getBlock();
        String id = plugin.earthBlocks().idAt(block);
        if (!machine(id)) return;
        var state = read(block, id);
        running.remove(block);
        block.getChunk().getPersistentDataContainer().remove(key(block));
        if (state.gas == Gas.AIR) plugin.giveItem(event.getPlayer(), plugin.earthItem(VALVE, 1));
        if (state.carbon >= 40) plugin.giveItem(event.getPlayer(), plugin.earthItem(CARBON, state.carbon / 40));
    }

    private void step() {
        for (int n = Math.min(4, running.size()); n > 0; n--) {
            var entry = running.pollFirstEntry();
            var block = entry.getKey();
            var world = block.getWorld();
            if (!world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) continue;
            long now = world.getGameTime();
            int ticks = Math.clamp(now - entry.getValue(), 0, 60);
            if (ticks < 10) {
                running.put(block, entry.getValue());
                continue;
            }
            String id = plugin.earthBlocks().idAt(block);
            if (!machine(id)) continue;
            running.put(block, now);
            var state = read(block, id);
            if (state.paused || !state.space() || state.synth() && state.carbon == 0) continue;
            var before = state.encode();
            if (state.intake && state.input < INPUT) feed(block, state, ticks);
            if (state.ready()) {
                int need = ticks * state.cost() - state.energy;
                if (need > 0) {
                    state.fast = EarthPower.drawHighPower(plugin, block, need);
                    state.energy += state.fast ? need : EarthPower.draw(plugin, block, 1, need);
                }
                state.advance(ticks);
            }
            if (!Arrays.equals(before, state.encode())) save(block, state);
        }
    }

    private void feed(Block block, State state, int ticks) {
        if (state.gas == Gas.AIR) {
            if (plugin.earthWorld(block.getWorld()) && block.getY() + 1 < block.getWorld().getMaxHeight()
                    && block.getRelative(BlockFace.UP).getType().isAir()) {
                state.input = Math.min(INPUT, state.input + 4 * ticks);
            }
            return;
        }
        if (state.gas == Gas.NITROGEN || state.input >= 500) return;
        boolean methane = state.gas == Gas.METHANE;
        var grid = EarthPower.trace(block, EarthPower::neighbours, plugin.earthBlocks()::idAt,
                id -> switch (state.gas) {
                    case HYDROGEN -> "volatile_gas_duct".equals(id) ? 1 : 0;
                    case OXYGEN -> EarthOxygen.pipe(id) ? 1 : 0;
                    default -> EarthFluids.pipe(id);
                }, (methane ? SYNTH : EarthElectrolyzer.ID)::equals);
        for (var source : grid.sources().stream().limit(4).toList()) {
            int need = Math.min(500, INPUT - state.input);
            if (methane) {
                var producer = read(source, SYNTH);
                int used = producer.drain(0, need);
                if (used != 0) save(source, producer);
                state.input += used;
            } else {
                state.input += state.synth() ? EarthElectrolyzer.drawHydrogen(plugin, source, need)
                        : EarthElectrolyzer.drawOxygen(plugin, source, need);
            }
            if (state.input >= 500) break;
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void interact(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        var block = event.getClickedBlock();
        String id = plugin.earthBlocks().idAt(block);
        if (!machine(id) || event.getPlayer().isSneaking() && event.hasItem() && event.getItem().getType().isBlock()) return;
        event.setCancelled(true);
        var menu = new EarthFluidMenu(plugin, event.getPlayer(), block, id);
        if (menu.valid()) panel(menu);
    }

    private Option action(EarthFluidMenu menu, Material icon, String label, Consumer<State> change) {
        return new Option(icon, label, () -> {
            var state = read(menu.block(), menu.id());
            change.accept(state);
            save(menu.block(), state);
            panel(menu);
        });
    }

    private void panel(EarthFluidMenu menu) {
        var s = read(menu.block(), menu.id());
        String status = s.paused ? "暂停" : !s.space() ? "输出槽已满或不兼容" : s.synth() && s.carbon == 0
                ? "缺少碳碎片" : !s.ready() ? "等待进气" : s.working ? "运行中" : s.energy < s.cost() ? "等待供电" : "就绪";
        String info = status + " · " + s.cost() + " gJ/t · " + (s.fast ? 2 : 3) + " tick/次"
                + "\n电源 电网或电池 · " + s.energy + " / 15000 gJ"
                + "\n输入 " + s.gas.name + " " + s.input + " / 4000 mB"
                + (s.synth() ? " · 碳余 " + s.carbon + " 次\n电解器接轻质气体管 · 16 氢 → 2 甲烷"
                : s.gas == Gas.AIR ? "\n主世界顶部留空 · 6 空气 → 2 液氮 + 1 液氧"
                : "\n2 气体 → 1 液体 · 甲烷制燃料");
        var options = new ArrayList<Option>();
        if (s.synth()) {
            options.add(action(menu, Material.COAL, "装入碳碎片 · 每片 40 次", state -> {
                int slot = menu.find(item -> CARBON.equals(plugin.earthId(item)));
                if (slot < 0) menu.player().sendMessage("背包缺少碳碎片。");
                else {
                    var stack = menu.player().getInventory().getItem(slot);
                    int n = Math.min(stack.getAmount(), (2560 - state.carbon) / 40);
                    state.carbon += n * 40;
                    stack.setAmount(stack.getAmount() - n);
                    menu.player().getInventory().setItem(slot, stack.getAmount() == 0 ? null : stack);
                }
            }));
        } else {
            if (s.input == 0 || s.gas == Gas.AIR) {
                for (var gas : new Gas[]{Gas.METHANE, Gas.OXYGEN, Gas.NITROGEN, Gas.AIR}) {
                    if (gas == s.gas) continue;
                    options.add(action(menu, Material.HOPPER, gas == Gas.AIR ? "安装大气阀" : "切换至" + gas.name,
                            state -> switchGas(menu, state, gas)));
                }
            }
            if (s.gas != Gas.AIR) options.add(action(menu, Material.BUCKET, "倒入匹配气罐", state -> pour(menu, state)));
            if (s.input == 1 && !s.intake) options.add(action(menu, Material.GLASS_BOTTLE, "排出剩余 1 mB 气体",
                    state -> { if (state.input == 1 && !state.intake) state.input = 0; }));
        }
        for (int i = 0; i < (s.synth() ? 1 : 2); i++) {
            int slot = i;
            var product = s.liquid[i];
            info += "\n输出 " + (i + 1) + " · " + product.name + " " + s.amount[i] + " / 2000 mB";
            if (s.amount[i] > 0) options.add(action(menu, Material.GLASS_BOTTLE, "用空罐取出 " + (i + 1) + " · " + product.name,
                    state -> extract(menu, state, slot, product)));
        }
        options.add(action(menu, Material.REDSTONE, "从背包电池供电", state -> {
            int slot = menu.find(item -> EarthPower.charge(plugin, item) > 0);
            if (slot < 0) menu.player().sendMessage("背包缺少有电的电池。");
            else {
                int charge = EarthPower.charge(plugin, menu.player().getInventory().getItem(slot));
                int used = Math.min(charge, ENERGY - state.energy);
                if (used > 0) EarthFluids.exchange(menu.player(), slot, EarthPower.battery(plugin, charge - used));
                state.energy += used;
                state.fast = false;
            }
        }));
        if (s.gas != Gas.NITROGEN) options.add(action(menu, Material.LEVER, s.intake ? "停止自动进气" : "开启自动进气",
                state -> state.intake = !s.intake));
        options.add(action(menu, Material.REPEATER, s.paused ? "恢复加工" : "暂停加工", state -> state.paused = !s.paused));
        options.add(new Option(Material.CLOCK, "刷新状态", () -> panel(menu)));
        menu.open(s.synth() ? "甲烷合成器" : "气体液化器", info, options.toArray(Option[]::new));
    }

    private void switchGas(EarthFluidMenu menu, State state, Gas gas) {
        if (gas == state.gas || state.input > 0 && state.gas != Gas.AIR) return;
        if (gas == Gas.AIR) {
            int slot = menu.find(item -> VALVE.equals(plugin.earthId(item)));
            if (slot < 0) {
                menu.player().sendMessage("背包缺少气体阀门。");
                return;
            }
            EarthFluids.exchange(menu.player(), slot, null);
        }
        if (state.gas == Gas.AIR) plugin.giveItem(menu.player(), plugin.earthItem(VALVE, 1));
        state.gas = gas;
        state.input = state.progress = 0;
        state.intake = true;
    }

    private int volume(ItemStack item, Liquid product) {
        if (!product.id.equals(plugin.earthId(item))) return 0;
        return Math.clamp(item.getItemMeta().getPersistentDataContainer().getOrDefault(volume,
                PersistentDataType.INTEGER, 1000), 0, 1000);
    }

    private ItemStack canister(Liquid product, int amount) {
        if (amount == 0) return plugin.earthItem(EMPTY, 1);
        if (product == Liquid.FUEL) return EarthFluids.fuelContainer(plugin, amount);
        var item = plugin.earthItem(product.id, 1);
        if (amount < 1000) {
            var meta = item.getItemMeta();
            meta.getPersistentDataContainer().set(volume, PersistentDataType.INTEGER, amount);
            meta.setLore(java.util.List.of(product.name + " " + amount + " / 1000 mB"));
            meta.setMaxStackSize(1);
            item.setItemMeta(meta);
        }
        return item;
    }

    private void pour(EarthFluidMenu menu, State state) {
        if (state.gas == Gas.AIR) return;
        Liquid product = state.gas == Gas.METHANE ? Liquid.METHANE : state.product();
        int slot = menu.find(item -> volume(item, product) > 0);
        if (slot < 0) {
            menu.player().sendMessage("背包缺少" + product.name + "罐。");
            return;
        }
        int amount = volume(menu.player().getInventory().getItem(slot), product);
        int factor = state.gas == Gas.METHANE ? 1 : 2;
        int used = Math.min(amount, (INPUT - state.input) / factor);
        if (used == 0) return;
        EarthFluids.exchange(menu.player(), slot, canister(product, amount - used));
        state.input += factor * used;
    }

    private void extract(EarthFluidMenu menu, State state, int slot, Liquid product) {
        if (state.liquid[slot] != product || state.amount[slot] == 0) return;
        int empty = menu.find(item -> EMPTY.equals(plugin.earthId(item)));
        if (empty == -1) {
            menu.player().sendMessage("背包缺少空液体罐。");
            return;
        }
        EarthFluids.exchange(menu.player(), empty, canister(product, state.drain(slot, 1000)));
    }
}
