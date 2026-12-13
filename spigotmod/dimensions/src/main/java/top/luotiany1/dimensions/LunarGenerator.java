package top.luotiany1.dimensions;

import java.util.List;
import java.util.Random;
import java.util.SplittableRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

final class LunarGenerator extends ChunkGenerator {
    static final int SURFACE = 74;
    private static final int LANDING_RESERVE = 12;
    private static final String PLAYTEST_WORLD = "shenggala_lunar_playtest";
    private static final String TERRAIN_WORLD = "shenggala_lunar_terrain";
    static final String ROCK_STATE = "minecraft:brown_mushroom_block[down=true,east=false,north=true,south=false,up=false,west=true]";

    private static final List<Deposit> DEPOSITS = List.of(
            new Deposit(LunarMaterials.Mineral.COPPER, 12, 65, 5, 3, 1, 2, 4, 0x4e8daa2f76a44dbbL),
            new Deposit(LunarMaterials.Mineral.TIN, 17, 48, 9, 3, 2, 2, 3, 0xd6cba682f684edf9L),
            new Deposit(LunarMaterials.Mineral.CRYSTAL, 23, 26, 16, 2, 3, 2, 2, 0x7a81cbe3b8953f53L));

    static Location arrival(World world) {
        return new Location(world, 0.5, SURFACE + 1, 0.5);
    }

    @Override
    public Location getFixedSpawnLocation(World world, Random random) {
        return arrival(world);
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(WorldInfo world) {
        return new BiomeProvider() {
            @Override
            public Biome getBiome(WorldInfo info, int x, int y, int z) {
                return Biome.THE_VOID;
            }

            @Override
            public List<Biome> getBiomes(WorldInfo info) {
                return List.of(Biome.THE_VOID);
            }
        };
    }

    @Override
    public void generateNoise(WorldInfo info, Random random, int chunkX, int chunkZ, ChunkData data) {
        boolean texturedTerrain = TERRAIN_WORLD.equals(info.getName());
        var surfaceRock = texturedTerrain ? Bukkit.createBlockData(ROCK_STATE) : null;
        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                int x = chunkX * 16 + localX;
                int z = chunkZ * 16 + localZ;
                int radius = Math.max(Math.abs(x), Math.abs(z));
                int height = surfaceHeight(info.getName(), x, z);
                Material floor = Material.TUFF;
                if (radius <= 4) {
                    floor = radius == 4 && (x == 0 || z == 0) ? Material.SEA_LANTERN : Material.POLISHED_DEEPSLATE;
                } else if (Math.floorMod(x * 13 + z * 23, 7) == 0) {
                    floor = Material.SMOOTH_BASALT;
                }
                data.setRegion(localX, info.getMinHeight(), localZ,
                        localX + 1, height, localZ + 1, Material.DEEPSLATE);
                if (texturedTerrain && radius > 4) {
                    data.setRegion(localX, height - 2, localZ, localX + 1, height + 1, localZ + 1, surfaceRock);
                } else {
                    data.setBlock(localX, height, localZ, floor);
                }
            }
        }
        visitNaturalMinerals(info.getSeed(), chunkX, chunkZ, (x, y, z, mineral) -> {
            if (y >= data.getMinHeight() && y <= surfaceHeight(info.getName(), chunkX * 16 + x, chunkZ * 16 + z)) {
                data.setBlock(x, y, z, mineral.carrier());
            }
        });
        visitExposedMinerals(info.getName(), info.getSeed(), chunkX, chunkZ,
                (x, y, z, mineral) -> data.setBlock(x, y, z, mineral.carrier()));
    }

    private static int surfaceHeight(String world, int x, int z) {
        int radius = Math.max(Math.abs(x), Math.abs(z));
        int height = radius <= 4 ? SURFACE : SURFACE + (int) Math.round(2 * Math.sin(x * 0.08) * Math.cos(z * 0.12));
        if (hasCrater(world) && radius > LANDING_RESERVE) {
            double distance = Math.hypot((x - 30) / 14.0, (z - 7) / 12.0);
            height -= (int) Math.round(9 * Math.max(0, 1 - distance * distance));
        }
        return height;
    }

    static void visitExposedMinerals(String world, long seed, int chunkX, int chunkZ, MineralVisitor visitor) {
        if (!hasCrater(world)) {
            return;
        }
        int startX = 26 + Math.floorMod(seed, 3);
        for (int x = startX; x < startX + 5; x++) {
            for (int z = 5; z <= 9; z++) {
                if (Math.floorDiv(x, 16) == chunkX && Math.floorDiv(z, 16) == chunkZ
                        && Math.floorMod(x * 7 + z * 11 + seed, 5) < 2) {
                    visitor.accept(Math.floorMod(x, 16), surfaceHeight(world, x, z), Math.floorMod(z, 16),
                            LunarMaterials.Mineral.COPPER);
                }
            }
        }
    }

    private static boolean hasCrater(String world) {
        return PLAYTEST_WORLD.equals(world) || TERRAIN_WORLD.equals(world);
    }

    static void visitNaturalMinerals(long seed, int chunkX, int chunkZ, MineralVisitor visitor) {
        int minX = chunkX * 16;
        int minZ = chunkZ * 16;
        for (Deposit deposit : DEPOSITS) {
            for (int cellX = Math.floorDiv(minX, deposit.spacing());
                    cellX <= Math.floorDiv(minX + 15, deposit.spacing()); cellX++) {
                for (int cellZ = Math.floorDiv(minZ, deposit.spacing());
                        cellZ <= Math.floorDiv(minZ + 15, deposit.spacing()); cellZ++) {
                    Vein vein = deposit.veinAt(seed, cellX, cellZ);
                    if (vein != null) {
                        vein.visit(minX, minZ, deposit.mineral(), visitor);
                    }
                }
            }
        }
    }

    @FunctionalInterface
    interface MineralVisitor {
        void accept(int localX, int y, int localZ, LunarMaterials.Mineral mineral);
    }

    private static boolean inLandingReserve(int x, int z) {
        return x >= -LANDING_RESERVE && x <= LANDING_RESERVE && z >= -LANDING_RESERVE && z <= LANDING_RESERVE;
    }

    private record Deposit(LunarMaterials.Mineral mineral, int spacing, int lowestCenter, int depthSpread,
                           int longRadius, int verticalRadius, int shortRadius, int emptyCellDenominator, long salt) {
        Vein veinAt(long worldSeed, int cellX, int cellZ) {
            SplittableRandom random = new SplittableRandom(worldSeed ^ salt
                    ^ (long) cellX * 0x632be59bd9b4e019L ^ (long) cellZ * 0x9e3779b97f4a7c15L);
            if (random.nextInt(emptyCellDenominator) == 0) {
                return null;
            }
            boolean alongX = random.nextBoolean();
            int radiusX = alongX ? longRadius : shortRadius;
            int radiusZ = alongX ? shortRadius : longRadius;
            // Each vein stays inside its seed cell, even when the cell straddles a chunk border.
            return new Vein(cellX * spacing + random.nextInt(radiusX, spacing - radiusX),
                    lowestCenter + random.nextInt(depthSpread),
                    cellZ * spacing + random.nextInt(radiusZ, spacing - radiusZ), radiusX, verticalRadius, radiusZ);
        }
    }

    private record Vein(int x, int y, int z, int radiusX, int radiusY, int radiusZ) {
        boolean contains(int blockX, int blockY, int blockZ) {
            double dx = (double) (blockX - x) / radiusX;
            double dy = (double) (blockY - y) / radiusY;
            double dz = (double) (blockZ - z) / radiusZ;
            return dx * dx + dy * dy + dz * dz <= 1;
        }

        void visit(int chunkMinX, int chunkMinZ, LunarMaterials.Mineral mineral, MineralVisitor visitor) {
            for (int blockX = Math.max(x - radiusX, chunkMinX);
                    blockX <= Math.min(x + radiusX, chunkMinX + 15); blockX++) {
                for (int blockZ = Math.max(z - radiusZ, chunkMinZ);
                        blockZ <= Math.min(z + radiusZ, chunkMinZ + 15); blockZ++) {
                    if (inLandingReserve(blockX, blockZ)) {
                        continue;
                    }
                    for (int blockY = y - radiusY; blockY <= y + radiusY; blockY++) {
                        if (contains(blockX, blockY, blockZ)) {
                            visitor.accept(blockX - chunkMinX, blockY, blockZ - chunkMinZ, mineral);
                        }
                    }
                }
            }
        }
    }
}
