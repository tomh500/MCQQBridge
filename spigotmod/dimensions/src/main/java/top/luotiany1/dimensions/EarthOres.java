package top.luotiany1.dimensions;

import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.world.ChunkPopulateEvent;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.persistence.PersistentDataType;

final class EarthOres implements Listener {
    enum Ore {
        TIN("tin", 22, 60),
        ALUMINUM("aluminum", 18, 45), SILICON("silicon", 3, 25);

        final String metal;
        final String id;
        final int attempts;
        final int height;

        Ore(String metal, int attempts, int height) {
            this.metal = metal;
            this.id = "earth_" + metal + "_ore";
            this.attempts = attempts;
            this.height = height;
        }

        static Ore find(String id) {
            if (id == null) return null;
            for (Ore ore : values()) if (ore.id.equals(id)) return ore;
            return null;
        }

        boolean harvestable(Material tool) {
            return switch (tool) {
                case IRON_PICKAXE, DIAMOND_PICKAXE, NETHERITE_PICKAXE -> true;
                case STONE_PICKAXE, COPPER_PICKAXE -> this == SILICON;
                default -> false;
            };
        }

        Drop harvest(boolean silk, int fortune, RandomGenerator random) {
            if (this != SILICON || silk) return new Drop(id, 1);
            int amount = fortune > 0 ? Math.max(1, random.nextInt(fortune + 2)) : 1;
            return new Drop("legacy_raw_silicon", Math.min(amount, 64));
        }

        Drop harvest(ItemStack tool) {
            return harvest(tool.containsEnchantment(Enchantment.SILK_TOUCH),
                    tool.getEnchantmentLevel(Enchantment.FORTUNE), java.util.concurrent.ThreadLocalRandom.current());
        }
    }

    record Drop(String id, int count) {}

    private final DimensionPlugin plugin;
    private final Set<Ore> enabled = EnumSet.noneOf(Ore.class);
    private final List<NamespacedKey> recipes = new java.util.ArrayList<>();
    private final NamespacedKey populated;

    EarthOres(DimensionPlugin plugin) {
        this.plugin = plugin;
        populated = new NamespacedKey(plugin, "earth_ores_v1");
    }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Ore ore : Ore.values()) {
            if (plugin.getConfig().getBoolean("earth-ores." + ore.metal + ".enabled", true)) enabled.add(ore);
            if (ore == Ore.SILICON) continue;
            var key = new NamespacedKey(plugin, "smelt_" + ore.id);
            var input = new RecipeChoice.ExactChoice(plugin.earthItem(ore.id, 1));
            var output = plugin.earthItem("legacy_ingot_" + ore.metal, 1);
            if (!Bukkit.addRecipe(new FurnaceRecipe(key, output, input, 0.5f, 200))) {
                throw new IllegalStateException("Cannot register " + key);
            }
            recipes.add(key);
        }
    }

    @EventHandler
    public void onDisable(PluginDisableEvent event) {
        if (event.getPlugin() == plugin) recipes.forEach(Bukkit::removeRecipe);
    }

    @EventHandler
    public void onPopulate(ChunkPopulateEvent event) {
        var chunk = event.getChunk();
        var world = chunk.getWorld();
        if (enabled.isEmpty() || !plugin.earthWorld(world)) return;
        var data = chunk.getPersistentDataContainer();
        if (data.has(populated)) return;
        data.set(populated, PersistentDataType.BYTE, (byte) 1);
        var blocks = plugin.earthBlocks();
        visit(world.getSeed(), chunk.getX(), chunk.getZ(), enabled, (x, y, z, ore) -> {
            if (y >= world.getMinHeight() && y < world.getMaxHeight()) {
                blocks.generateOre(chunk.getBlock(x, y, z), ore);
            }
        });
    }

    interface Visitor {
        void accept(int x, int y, int z, Ore ore);
    }

    // Replay the four possible source chunks for the original +8 offset. Never load or write neighbours.
    static void visit(long seed, int chunkX, int chunkZ, Set<Ore> enabled, Visitor visitor) {
        for (Ore ore : Ore.values()) {
            if (!enabled.contains(ore)) continue;
            for (int dx = -1; dx <= 0; dx++) {
                for (int dz = -1; dz <= 0; dz++) {
                    var random = new Random(seed ^ ((chunkX + dx) * 341873128712L)
                            // Preserve the old vein seeds after removing copper (formerly ordinal zero).
                            ^ ((chunkZ + dz) * 132897987541L) ^ ((ore.ordinal() + 1L) * 0x9e3779b97f4a7c15L));
                    for (int i = 0; i < ore.attempts; i++) {
                        int x = (chunkX + dx) * 16 + 8 + random.nextInt(16);
                        int z = (chunkZ + dz) * 16 + 8 + random.nextInt(16);
                        int y = random.nextInt(ore.height);
                        vein(random, x, y, z, chunkX * 16, chunkZ * 16, ore, visitor);
                    }
                }
            }
        }
    }

    // Match the 1.7.10 MathHelper float lookup without retaining a 65536-element table.
    private static float sine(float angle, int phase) {
        int index = (int) (angle * 10430.378f + phase) & 65535;
        return (float) Math.sin(index * Math.PI * 2 / 65536);
    }

    private static void vein(Random random, int x, int y, int z, int originX, int originZ, Ore ore, Visitor visitor) {
        final int size = 7;
        float angle = random.nextFloat() * (float) Math.PI;
        float sx = sine(angle, 0) * size / 8, sz = sine(angle, 16384) * size / 8;
        // Round endpoints in world space so neighbouring chunks replay exactly the same vein.
        double x0 = x + sx, x1 = x - sx, z0 = z + sz, z1 = z - sz;
        int start = y + random.nextInt(3) - 2, end = y + random.nextInt(3) - 2;
        for (int step = 0; step <= size; step++) {
            float bulge = 1 + sine(step * (float) Math.PI / size, 0);
            double radius = 0.5 + bulge * (random.nextDouble() * size / 32);
            double cx = x0 + (x1 - x0) * step / size - originX;
            double cz = z0 + (z1 - z0) * step / size - originZ;
            double cy = start + (end - start) * (double) step / size;
            for (int bx = Math.max(0, (int) Math.floor(cx - radius)); bx <= 15 && bx <= cx + radius; bx++) {
                for (int bz = Math.max(0, (int) Math.floor(cz - radius)); bz <= 15 && bz <= cz + radius; bz++) {
                    for (int by = Math.max(0, (int) Math.floor(cy - radius)); by <= cy + radius; by++) {
                        double dx = bx + 0.5 - cx, dy = by + 0.5 - cy, dz = bz + 0.5 - cz;
                        if (dx * dx + dy * dy + dz * dz < radius * radius) visitor.accept(bx, by, bz, ore);
                    }
                }
            }
        }
    }
}
