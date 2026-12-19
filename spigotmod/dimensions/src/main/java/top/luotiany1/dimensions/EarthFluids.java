package top.luotiany1.dimensions;

import java.util.Random;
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
    private final NamespacedKey fill;
    private final java.util.Map<Player, Long> cooldowns = new java.util.WeakHashMap<>();

    EarthFluids(DimensionPlugin plugin) {
        this.plugin = plugin;
        flow = new EarthFlow(plugin);
        fill = new NamespacedKey(plugin, "oil_fill_mb");
        populated = new NamespacedKey(plugin, "earth_oil_v1");
        factor = plugin.getConfig().getDouble("earth-oil.factor", 1.8);
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        flow.register();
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
            if (adjacent.isLiquid() || face != BlockFace.UP && adjacent.isEmpty()) return false;
        }
        return true;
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

    private static Machine read(DimensionPlugin plugin, Block block, boolean generator) {
        long now = block.getWorld().getGameTime();
        Machine m = Machine.read(block.getChunk().getPersistentDataContainer().get(key(plugin, block),
                PersistentDataType.LONG_ARRAY), now);
        if (generator) m.generate(now);
        else m.refine(now);
        return m;
    }

    private static void save(DimensionPlugin plugin, Block block, Machine m) {
        block.getChunk().getPersistentDataContainer().set(key(plugin, block), PersistentDataType.LONG_ARRAY, m.encode());
    }

    static boolean takeEnergy(DimensionPlugin plugin, Block machine, int amount) {
        return amount > 0 && draw(plugin, machine, amount, amount) == amount;
    }

    private static int draw(DimensionPlugin plugin, Block machine, int minimum, int maximum) {
        for (var face : FACES) {
            if (!loaded(machine, face)) continue;
            int y = machine.getY() + face.getModY();
            if (y < machine.getWorld().getMinHeight() || y >= machine.getWorld().getMaxHeight()) continue;
            Block block = machine.getRelative(face);
            if (!GENERATOR.equals(plugin.earthBlocks().idAt(block))) continue;
            Machine generator = read(plugin, block, true);
            if (generator.energy < minimum) continue;
            int amount = Math.min(maximum, generator.energy);
            generator.energy -= amount;
            save(plugin, block, generator);
            return amount;
        }
        return 0;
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
        boolean bucket = held.getType() == Material.BUCKET && !held.hasItemMeta();
        boolean machine = REFINERY.equals(id) || GENERATOR.equals(id);
        boolean source = CatalogBlocks.isFluid(id);
        if (!machine && !source && !OIL_BUCKET.equals(item) && !FUEL_BUCKET.equals(item)) return;
        if (machine && player.isSneaking() && !held.getType().isAir() && held.getType().isBlock()) return;
        event.setCancelled(true);
        if (!DimensionPlugin.canPlay(player) || player.getGameMode() == GameMode.SPECTATOR) return;
        if (!machine && player.getGameMode() == GameMode.ADVENTURE) return;
        if (machine) {
            boolean generator = GENERATOR.equals(id);
            var m = read(plugin, block, generator);
            if (generator) generator(player, m, held, item);
            else refine(player, block, m, item, bucket);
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
        return mb >= 0 && mb < UNIT && mb % 200 == 0 ? mb + 200 : -1;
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
            int mb = items[i].getItemMeta().getPersistentDataContainer().getOrDefault(fill, PersistentDataType.INTEGER, -1);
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
        ItemStack output = plugin.earthItem(amount == UNIT ? OIL_CAN : "core_oil_canister", 1);
        if (amount < UNIT) {
            var meta = output.getItemMeta();
            meta.getPersistentDataContainer().set(fill, PersistentDataType.INTEGER, amount);
            meta.setLore(java.util.List.of("原油 " + amount + " / 1000 mB"));
            output.setItemMeta(meta);
        }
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

    private void generator(Player player, Machine m, ItemStack held, String id) {
        if ("legacy_battery_empty".equals(id) && m.energy >= BATTERY) {
            exchange(player, plugin.earthItem("legacy_battery_full", 1));
            m.energy -= BATTERY;
        } else if (m.burn == 0 && !held.hasItemMeta()) {
            m.burn = switch (held.getType()) {
                case COAL, CHARCOAL -> 320;
                case COAL_BLOCK -> 3200;
                default -> 0;
            };
            if (m.burn > 0) exchange(player, null);
        }
        player.sendMessage("燃煤发电机 · 储能 " + m.energy + " gJ · 剩余燃烧 " + m.burn + " tick。手持煤或空电池右键。");
    }

    private void refine(Player player, Block block, Machine m, String id, boolean bucket) {
        int input = OIL_BUCKET.equals(id) || OIL_CAN.equals(id) ? UNIT : 0;
        if ("core_oil_canister".equals(id)) {
            var held = player.getInventory().getItemInMainHand();
            int partial = held.getItemMeta().getPersistentDataContainer().getOrDefault(fill, PersistentDataType.INTEGER, -1);
            if (held.getAmount() == 1 && nextFill(partial) > 0) input = partial;
        }
        if (input > 0 && m.oil <= TANK - input) {
            exchange(player, OIL_BUCKET.equals(id) ? new ItemStack(Material.BUCKET) : plugin.earthItem(EMPTY, 1));
            m.oil += input;
        } else if ((EMPTY.equals(id) || bucket) && m.fuel >= UNIT) {
            exchange(player, plugin.earthItem(bucket ? FUEL_BUCKET : FUEL_CAN, 1));
            m.fuel -= UNIT;
        } else if ("legacy_battery_full".equals(id) && m.energy <= 500000 - BATTERY) {
            exchange(player, plugin.earthItem("legacy_battery_empty", 1));
            m.energy += BATTERY;
        }
        int needed = Math.min(Math.min(m.oil, TANK - m.fuel) * COST - m.energy, 500000 - m.energy);
        if (needed > 0) m.energy += draw(plugin, block, 1, needed);
        player.sendMessage("炼油机 · 原油 " + m.oil + " / 24000 mB · 燃料 " + m.fuel
                + " / 24000 mB · 储能 " + m.energy + " gJ。右键放入原油、满电池或取出整罐燃料。");
    }

    private static void exchange(Player player, ItemStack output) {
        var inventory = player.getInventory();
        var held = inventory.getItemInMainHand();
        if (held.getAmount() == 1) {
            inventory.setItemInMainHand(output);
            return;
        }
        held.setAmount(held.getAmount() - 1);
        inventory.setItemInMainHand(held);
        if (output != null) inventory.addItem(output).values().forEach(stack ->
                player.getWorld().dropItemNaturally(player.getLocation(), stack));
    }
}
