package top.luotiany1.dimensions;

import java.util.Random;
import java.util.function.Predicate;
import top.luotiany1.dimensions.EarthFluidMenu.Option;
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
import org.bukkit.event.world.ChunkPopulateEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

final class EarthFluids implements Listener {
    static final int TANK = 24000, UNIT = 1000, BATTERY = 15000, COST = 120;
    static final String OIL = "unrefined_feedstock", FUEL = "liquid_propellant";
    private static final String REFINERY = "liquid_processor", GENERATOR = "coal_generator";
    private static final String EMPTY = "legacy_liquid_canister_empty";
    private static final String OIL_CAN = "legacy_oil_canister_full", FUEL_CAN = "legacy_fuel_canister_full";
    private static final String OIL_BUCKET = "core_bucket_oil", FUEL_BUCKET = "core_bucket_fuel";
    private static final BlockFace[] FACES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST,
            BlockFace.WEST, BlockFace.UP, BlockFace.DOWN};
    private final DimensionPlugin plugin;
    private final NamespacedKey populated;
    private final double factor;
    private final EarthFlow flow;
    private final java.util.Map<Player, Long> cooldowns = new java.util.WeakHashMap<>();

    EarthFluids(DimensionPlugin plugin) {
        this.plugin = plugin;
        flow = new EarthFlow(plugin);
        populated = new NamespacedKey(plugin, "earth_oil_v1");
        factor = plugin.getConfig().getDouble("earth-oil.factor", 1.8);
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        flow.register();
        new EarthPower(plugin).register();
    }

    record Field(int x, int y, int z, int radius) {
        boolean contains(int dx, int dy, int dz) {
            return Math.abs(dy) <= radius - 2 && dx * dx + dy * dy * 3 + dz * dz <= radius * radius;
        }
    }

    static Field field(long seed, int cx, int cz, double factor, String biome) {
        if (!(factor > 0) || biome.equals("the_end") || biome.equals("nether_wastes")) return null;
        double chance = Math.min(0.2, 0.08 * factor);
        if (biome.contains("ocean") || biome.equals("desert")) chance *= 1.8;
        if (biome.contains("peak") || biome.contains("windswept")) chance *= 0.5;
        var rng = new Random(seed);
        long a = rng.nextInt() / 2L * 2L + 1, b = rng.nextInt() / 2L * 2L + 1;
        rng.setSeed((cx * 16L * a + cz * 16L * b) ^ seed);
        double first = rng.nextDouble(), second = rng.nextDouble();
        if (first > chance && second > chance) return null;
        int y = 17 + rng.nextInt(10) + rng.nextInt(5);
        return new Field(rng.nextInt(16), y, rng.nextInt(16), 3 + rng.nextInt(5));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void populate(ChunkPopulateEvent event) {
        var chunk = event.getChunk();
        var world = chunk.getWorld();
        if (!plugin.earthWorld(world) || factor <= 0 || world.getMinHeight() > 11 || world.getMaxHeight() <= 36) return;
        var data = chunk.getPersistentDataContainer();
        if (data.has(populated)) return;
        data.set(populated, PersistentDataType.BYTE, (byte) 1);
        var biome = chunk.getBlock(8, 24, 8).getBiome().getKey().getKey();
        // Replay neighbouring centres, writing only the current chunk. Do not generate adjacent chunks.
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            var field = field(world.getSeed(), chunk.getX() + dx, chunk.getZ() + dz, factor, biome);
            if (field == null) continue;
            int x0 = field.x + dx * 16, z0 = field.z + dz * 16, r = field.radius;
            for (int x = Math.max(0, x0 - r); x <= Math.min(15, x0 + r); x++) {
                for (int z = Math.max(0, z0 - r); z <= Math.min(15, z0 + r); z++) {
                    for (int dy = 2 - r; dy <= r - 2; dy++) {
                        if (!field.contains(x - x0, dy, z - z0)) continue;
                        Block block = chunk.getBlock(x, field.y + dy, z);
                        if (block.getType() == Material.STONE && enclosed(block)) {
                            plugin.earthBlocks().setFluid(block, OIL);
                            if (block.getRelative(BlockFace.UP).isEmpty()) flow.changed(block);
                        }
                    }
                }
            }
        }
    }

    private static boolean enclosed(Block block) {
        for (var face : FACES) {
            if (!loaded(block, face)) continue;
            var adjacent = block.getRelative(face);
            if (face == BlockFace.UP) {
                if (!allowsOilBelow(adjacent.getType())) return false;
            } else if (adjacent.isLiquid() || adjacent.isEmpty()) return false;
        }
        return true;
    }

    static boolean allowsOilBelow(Material roof) {
        return roof != Material.SAND && roof != Material.RED_SAND && roof != Material.GRAVEL;
    }

    private static boolean loaded(Block block, BlockFace face) {
        return block.getWorld().isChunkLoaded((block.getX() + face.getModX()) >> 4, (block.getZ() + face.getModZ()) >> 4);
    }

    // Machine state is settled on access using game ticks. Generation has a bounded burn and cooldown.
    static final class Machine {
        long tick;
        int oil, fuel, energy, burn, heat;

        Machine(long now) { tick = now; }

        void generate(long now) {
            for (long left = now - tick; left > 0 && (burn > 0 || heat > 0); left--) {
                energy = Math.min(500000, energy + Math.max(0, heat / 1000 - 30));
                if (burn > 0) {
                    burn--;
                    heat = Math.min(150000, heat + Math.max(300, heat / 200));
                } else heat = Math.max(0, heat - 300);
            }
            tick = now;
        }

        void refine(long now) {
            int available = Math.min(Math.min(oil, TANK - fuel), energy / COST);
            int amount = Math.clamp((now - tick) / 2, 0, available);
            oil -= amount;
            fuel += amount;
            energy -= amount * COST;
            tick = amount == available ? now : tick + 2L * amount;
        }

        int fillOil(int amount, boolean bucket) {
            if (amount <= 0 || bucket && (amount != UNIT || TANK - oil < UNIT)) return 0;
            int accepted = Math.min(amount, TANK - oil);
            oil += accepted;
            return accepted;
        }

        int drainFuel(int limit, boolean bucket) {
            if (limit <= 0 || bucket && (limit != UNIT || fuel < UNIT)) return 0;
            int drained = Math.min(limit, fuel);
            fuel -= drained;
            return drained;
        }

        boolean tanksEmpty() {
            return oil == 0 && fuel == 0;
        }

        long[] encode() { return new long[]{tick, oil, fuel, energy, burn, heat}; }

        static Machine read(long[] values, long now) {
            if (values == null || values.length != 6) return new Machine(now);
            Machine m = new Machine(Math.clamp(values[0], 0, now));
            m.oil = Math.clamp(values[1], 0, TANK);
            m.fuel = Math.clamp(values[2], 0, TANK);
            m.energy = Math.clamp(values[3], 0, 500000);
            m.burn = Math.clamp(values[4], 0, 3200);
            m.heat = Math.clamp(values[5], 0, 150000);
            return m;
        }
    }

    private static NamespacedKey key(DimensionPlugin plugin, Block block) {
        int pos = block.getY() << 8 | (block.getX() & 15) << 4 | block.getZ() & 15;
        return new NamespacedKey(plugin, "earth_power_v1/" + pos);
    }

    static Machine read(DimensionPlugin plugin, Block block, boolean generator) {
        long now = block.getWorld().getGameTime();
        Machine m = Machine.read(block.getChunk().getPersistentDataContainer().get(key(plugin, block),
                PersistentDataType.LONG_ARRAY), now);
        if (generator) m.generate(now);
        else m.refine(now);
        return m;
    }

    static void save(DimensionPlugin plugin, Block block, Machine m) {
        block.getChunk().getPersistentDataContainer().set(key(plugin, block), PersistentDataType.LONG_ARRAY, m.encode());
    }

    static boolean takeEnergy(DimensionPlugin plugin, Block machine, int amount) {
        return amount > 0 && EarthPower.draw(plugin, machine, amount, amount) == amount;
    }

    static int pipe(String id) {
        return "sealed_liquidpipe_stone".equals(id) || "sealed_liquidpipe_cobblestone".equals(id) ? 1 : 0;
    }

    static int drawFuel(DimensionPlugin plugin, Block loader, int limit) {
        if (limit <= 0 || !"propellant_transfer".equals(plugin.earthBlocks().idAt(loader))) return 0;
        var network = EarthPower.trace(loader, EarthPower::neighbours, plugin.earthBlocks()::idAt,
                EarthFluids::pipe, REFINERY::equals);
        int total = 0;
        int powerChecks = 0;
        int size = network.sources().size();
        if (size == 0) return 0;
        int start = Math.floorMod(loader.getWorld().getGameTime() / 20, size);
        for (int i = 0; i < size; i++) {
            Block refinery = network.sources().get((start + i) % size);
            var m = read(plugin, refinery, false);
            int drained = m.drainFuel(limit - total, false);
            // Bound nested power-grid searches even on a pipe with many attached refineries.
            if (m.oil > 0 && m.energy < COST && powerChecks++ < 4) {
                replenish(plugin, refinery, m);
                save(plugin, refinery, m);
            } else if (drained > 0) save(plugin, refinery, m);
            total += drained;
            if (total == limit) break;
        }
        return total;
    }

    private static void replenish(DimensionPlugin plugin, Block block, Machine m) {
        int needed = Math.min(Math.min(m.oil, TANK - m.fuel) * COST - m.energy, 500000 - m.energy);
        if (needed > 0) m.energy += EarthPower.draw(plugin, block, 1, needed);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (!event.canBuild()) return;
        String id = plugin.earthId(event.getItemInHand());
        if (GENERATOR.equals(id) || REFINERY.equals(id)) {
            var block = event.getBlock();
            block.getChunk().getPersistentDataContainer().remove(key(plugin, block));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectRefinery(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!REFINERY.equals(plugin.earthBlocks().idAt(block))) return;
        Machine refinery = read(plugin, block, false);
        if (refinery.tanksEmpty()) return;
        event.setCancelled(true);
        event.getPlayer().sendMessage("炼油机内还有原油 " + refinery.oil + " mB、燃料 " + refinery.fuel
                + " mB。用空液体罐取出燃料，剩余原油需供电炼完。清空两槽后即可拆除。");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void clear(BlockBreakEvent event) {
        Block block = event.getBlock();
        String id = plugin.earthBlocks().idAt(block);
        if (GENERATOR.equals(id) || REFINERY.equals(id)) {
            block.getChunk().getPersistentDataContainer().remove(key(plugin, block));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interact(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        String id = plugin.earthBlocks().idAt(block);
        ItemStack held = player.getInventory().getItemInMainHand();
        String item = plugin.earthId(held);
        if ("propellant_transfer".equals(id) && FUEL_BUCKET.equals(item)) return;
        boolean bucket = held.getType() == Material.BUCKET && !held.hasItemMeta();
        boolean machine = REFINERY.equals(id) || GENERATOR.equals(id);
        boolean source = CatalogBlocks.isFluid(id);
        if (!machine && !source && !OIL_BUCKET.equals(item) && !FUEL_BUCKET.equals(item)) return;
        if (machine && player.isSneaking() && !held.getType().isAir() && held.getType().isBlock()) return;
        event.setCancelled(true);
        if (!DimensionPlugin.canPlay(player) || player.getGameMode() == GameMode.SPECTATOR) return;
        if (!machine && player.getGameMode() == GameMode.ADVENTURE) return;
        if (machine) {
            if (held.getType().isAir()) {
                panel(new EarthFluidMenu(plugin, player, block, id));
                return;
            }
            boolean generator = GENERATOR.equals(id);
            var m = read(plugin, block, generator);
            int slot = player.getInventory().getHeldItemSlot();
            if (generator) generator(player, m, slot);
            else refine(player, block, m, slot);
            save(plugin, block, m);
        } else if (source) {
            if (OIL.equals(id) && ("legacy_oil_extractor".equals(item) || "core_oil_extractor".equals(item))) {
                extract(player, block);
                return;
            }
            if (!bucket && !EMPTY.equals(item)) return;
            if (!drainAllowed(player, block, id)) return;
            boolean oil = OIL.equals(id);
            var output = plugin.earthItem(bucket ? (oil ? OIL_BUCKET : FUEL_BUCKET) : (oil ? OIL_CAN : FUEL_CAN), 1);
            plugin.earthBlocks().setFluid(block, null);
            flow.changed(block);
            exchange(player, output);
        } else {
            int y = block.getY() + event.getBlockFace().getModY();
            if (y < block.getWorld().getMinHeight() || y >= block.getWorld().getMaxHeight()
                    || !loaded(block, event.getBlockFace())) return;
            Block target = block.getRelative(event.getBlockFace());
            if (!target.isEmpty() || !target.getWorld().getWorldBorder().isInside(target.getLocation())) return;
            var before = target.getState();
            String fluid = OIL_BUCKET.equals(item) ? OIL : FUEL;
            target.setType(LunarBlockCatalog.find(fluid).orElseThrow().placedCarrier(), false);
            var check = new BlockPlaceEvent(target, before, block, held, player, true, EquipmentSlot.HAND);
            Bukkit.getPluginManager().callEvent(check);
            if (check.isCancelled() || !check.canBuild()) {
                before.update(true, false);
                return;
            }
            plugin.earthBlocks().setFluid(target, fluid);
            flow.changed(target);
            exchange(player, new ItemStack(Material.BUCKET));
        }
    }

    private boolean drainAllowed(Player player, Block block, String id) {
        if (!block.getWorld().getWorldBorder().isInside(block.getLocation())) return false;
        var check = new BlockBreakEvent(block, player);
        check.setDropItems(false);
        Bukkit.getPluginManager().callEvent(check);
        return !check.isCancelled() && id.equals(plugin.earthBlocks().idAt(block));
    }

    static int nextFill(int mb) {
        // The refinery can return a canister with any remaining volume.
        return mb >= 0 && mb < UNIT ? Math.min(UNIT, mb + 200) : -1;
    }

    private static int partial(DimensionPlugin plugin, ItemStack stack, boolean oil) {
        if (stack.getAmount() != 1) return 0;
        var key = new NamespacedKey(plugin, oil ? "oil_fill_mb" : "fuel_fill_mb");
        int amount = stack.getItemMeta().getPersistentDataContainer().getOrDefault(key, PersistentDataType.INTEGER, 0);
        return amount > 0 && amount < UNIT ? amount : 0;
    }

    static int fuelVolume(DimensionPlugin plugin, ItemStack stack) {
        String id = plugin.earthId(stack);
        if (FUEL_CAN.equals(id)) return UNIT;
        return "core_fuel_canister".equals(id) ? partial(plugin, stack, false) : 0;
    }

    static ItemStack fuelContainer(DimensionPlugin plugin, int amount) {
        return container(plugin, amount, false);
    }

    private static ItemStack container(DimensionPlugin plugin, int amount, boolean oil) {
        if (amount < 0 || amount > UNIT) throw new IllegalArgumentException("Canister capacity exceeded");
        if (amount == 0) return plugin.earthItem(EMPTY, 1);
        if (amount == UNIT) return plugin.earthItem(oil ? OIL_CAN : FUEL_CAN, 1);
        var output = plugin.earthItem(oil ? "core_oil_canister" : "core_fuel_canister", 1);
        var meta = output.getItemMeta();
        meta.setMaxStackSize(1);
        var key = new NamespacedKey(plugin, oil ? "oil_fill_mb" : "fuel_fill_mb");
        meta.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, amount);
        meta.setLore(java.util.List.of((oil ? "原油 " : "燃料 ") + amount + " / 1000 mB"));
        output.setItemMeta(meta);
        return output;
    }

    private void extract(Player player, Block block) {
        var inventory = player.getInventory();
        if (flow.currentTick() < cooldowns.getOrDefault(player, 0L)) return;
        int empty = -1, partial = -1, volume = 0;
        var items = inventory.getStorageContents();
        for (int i = 0; i < items.length; i++) {
            String id = plugin.earthId(items[i]);
            if (EMPTY.equals(id) && empty < 0) empty = i;
            if (!"core_oil_canister".equals(id) || items[i].getAmount() != 1) continue;
            int mb = partial(plugin, items[i], true);
            if (mb > 0 && nextFill(mb) > 0) {
                partial = i;
                volume = mb;
                break;
            }
        }
        int slot = partial >= 0 ? partial : empty;
        if (slot < 0) {
            player.sendMessage("背包中需要空液体罐或未装满的原油罐。");
            return;
        }
        int target = items[slot].getAmount() == 1 ? slot : inventory.firstEmpty();
        if (target < 0) {
            player.sendMessage("请为原油罐留出一个空位。");
            return;
        }
        int amount = nextFill(volume);
        ItemStack output = container(plugin, amount, true);
        if (!drainAllowed(player, block, OIL)) return;
        plugin.earthBlocks().setFluid(block, null);
        flow.changed(block);
        if (target != slot) {
            items[slot].setAmount(items[slot].getAmount() - 1);
            inventory.setItem(slot, items[slot]);
        }
        inventory.setItem(target, output);
        cooldowns.put(player, flow.currentTick() + 5);
        player.sendMessage("原油罐 " + amount + " / 1000 mB");
    }

    private void panel(EarthFluidMenu menu) {
        boolean generator = GENERATOR.equals(menu.id());
        var m = read(plugin, menu.block(), generator);
        if (!generator) replenish(plugin, menu.block(), m);
        save(plugin, menu.block(), m);
        var refresh = new Option(Material.CLOCK, "刷新状态", () -> panel(menu));
        if (generator) {
            menu.open("燃煤发电机", generatorInfo(m),
                    new Option(Material.COAL, "投入背包燃料", () -> transfer(menu, s -> burnTime(s) > 0)),
                    new Option(Material.REDSTONE, "为背包电池充电", () -> transfer(menu, s -> {
                        int charge = EarthPower.charge(plugin, s);
                        return charge >= 0 && charge < BATTERY;
                    })), refresh);
        } else {
            menu.open("炼油机", refineryInfo(m),
                    new Option(Material.LAVA_BUCKET, "倒入背包原油", () -> {
                        int room = TANK - read(plugin, menu.block(), false).oil;
                        transfer(menu, s -> oilVolume(s) > 0 && (room >= UNIT || !OIL_BUCKET.equals(plugin.earthId(s))));
                    }),
                    new Option(Material.BUCKET, "灌装背包容器", () -> {
                        int available = read(plugin, menu.block(), false).fuel;
                        transfer(menu, s -> {
                            int volume = fuelVolume(plugin, s);
                            return EMPTY.equals(plugin.earthId(s)) || volume > 0 && volume < UNIT
                                    || s.getType() == Material.BUCKET && !s.hasItemMeta() && available >= UNIT;
                        });
                    }),
                    new Option(Material.REDSTONE, "从背包电池供电",
                            () -> transfer(menu, s -> EarthPower.charge(plugin, s) > 0)), refresh);
        }
    }

    static String generatorInfo(Machine m) {
        return "燃料槽 · 煤 / 木炭 / 煤块，剩余 " + m.burn + " tick\n"
                + "发电 " + Math.max(0, m.heat / 1000 - 30) + " gJ/t · 储能 " + m.energy + " / 500000 gJ\n"
                + "输出 · 电网或基础电池，充电后返还背包";
    }

    static String refineryInfo(Machine m) {
        String status = m.fuel >= TANK ? "输出已满" : m.oil == 0 ? "缺油" : m.energy < COST ? "缺电" : "炼制中";
        return status + " · 每 2 tick 消耗 " + COST + " gJ，转化 1 mB\n"
                + "输入 · 原油桶 / 罐 " + m.oil + " / " + TANK + " mB\n"
                + "供电 · 电池 / 电网 " + m.energy + " / 500000 gJ\n"
                + "输出 · 燃料 " + m.fuel + " / " + TANK + " mB\n空桶需 1000 mB，罐可分次装，容器返还背包";
    }

    private void transfer(EarthFluidMenu menu, Predicate<ItemStack> accepts) {
        int slot = menu.find(accepts);
        if (slot < 0) menu.player().sendMessage("背包中没有符合条件的物品，或储量不足。");
        else {
            boolean generator = GENERATOR.equals(menu.id());
            var m = read(plugin, menu.block(), generator);
            if (generator) generator(menu.player(), m, slot);
            else refine(menu.player(), menu.block(), m, slot);
            save(plugin, menu.block(), m);
        }
        panel(menu);
    }

    private static int burnTime(ItemStack held) {
        if (held.hasItemMeta()) return 0;
        return switch (held.getType()) {
            case COAL, CHARCOAL -> 320;
            case COAL_BLOCK -> 3200;
            default -> 0;
        };
    }

    private void generator(Player player, Machine m, int slot) {
        var held = player.getInventory().getItem(slot);
        int charge = EarthPower.charge(plugin, held);
        if (charge >= 0 && charge < BATTERY && m.energy > 0) {
            int output = Math.min(BATTERY - charge, m.energy);
            exchange(player, slot, EarthPower.battery(plugin, charge + output));
            m.energy -= output;
        } else if (m.burn == 0) {
            m.burn = burnTime(held);
            if (m.burn > 0) exchange(player, slot, null);
        }
        player.sendMessage("燃煤发电机 · 储能 " + m.energy + " gJ · 剩余燃烧 " + m.burn + " tick。手持煤或空电池右键。");
    }

    private int oilVolume(ItemStack held) {
        String id = plugin.earthId(held);
        if (OIL_BUCKET.equals(id) || OIL_CAN.equals(id)) return UNIT;
        return "core_oil_canister".equals(id) ? partial(plugin, held, true) : 0;
    }

    private void refine(Player player, Block block, Machine m, int slot) {
        var held = player.getInventory().getItem(slot);
        String id = plugin.earthId(held);
        boolean bucket = held.getType() == Material.BUCKET && !held.hasItemMeta();
        int input = oilVolume(held);
        int fuel = fuelVolume(plugin, held);
        if (input > 0) {
            int accepted = m.fillOil(input, OIL_BUCKET.equals(id));
            if (accepted > 0) exchange(player, slot, OIL_BUCKET.equals(id)
                    ? new ItemStack(Material.BUCKET) : container(plugin, input - accepted, true));
        } else if (EMPTY.equals(id) || bucket || fuel > 0) {
            int drained = m.drainFuel(UNIT - fuel, bucket);
            if (drained > 0) exchange(player, slot, bucket ? plugin.earthItem(FUEL_BUCKET, 1)
                    : fuelContainer(plugin, fuel + drained));
        } else if (m.energy < 500000) {
            int charge = EarthPower.charge(plugin, held);
            if (charge > 0) {
                int accepted = Math.min(charge, 500000 - m.energy);
                exchange(player, slot, EarthPower.battery(plugin, charge - accepted));
                m.energy += accepted;
            }
        }
        replenish(plugin, block, m);
        player.sendMessage("炼油机 · 原油 " + m.oil + " / 24000 mB · 燃料 " + m.fuel
                + " / 24000 mB · 储能 " + m.energy + " gJ。右键放入原油、电池或补充燃料罐。");
    }

    static void exchange(Player player, ItemStack output) {
        exchange(player, player.getInventory().getHeldItemSlot(), output);
    }

    static void exchange(Player player, int slot, ItemStack output) {
        var inventory = player.getInventory();
        var held = inventory.getItem(slot);
        if (held.getAmount() == 1) {
            inventory.setItem(slot, output);
            return;
        }
        held.setAmount(held.getAmount() - 1);
        inventory.setItem(slot, held);
        if (output != null) inventory.addItem(output).values().forEach(stack ->
                player.getWorld().dropItemNaturally(player.getLocation(), stack));
    }
}
